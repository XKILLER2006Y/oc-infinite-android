//! The phone's copy of the Infinite route engine.
//!
//! `infinite-core` is the same crate the desktop app links: it owns the modes,
//! the userspace WARP tunnel, the free-limit watcher and the resume logic. This
//! binary gives that engine a process on Android and a loopback control API for
//! the app, so rotation does not need a PC, Termux or a second Node process.
//!
//! It also installs a `curl` shim. `infinite-core` checks the exit IP by running
//! `curl`; Android has no curl, so the shim forwards those few calls back into
//! this binary and answers them with reqwest.

use std::io::Read;
use std::net::{TcpStream, ToSocketAddrs};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use infinite_core::engine::{
    self, StatusEvent, auto_connect, cancel_rotation, check_ip, clear_burned, cut_to_none,
    fetch_list, force_unlock, get_mode, get_options, known_ip, lock_holder, new_ip, prepare_mode,
    proxy_env, set_auto_route, set_options, set_sidecar, shutdown_children, switch_mode,
    unlock_epoch, lock,
};
use infinite_core::host::{self, HostPaths};
use infinite_core::watch;
use infinite_core::{agents_md, providers};
use serde_json::{json, Value};

const DEFAULT_PORT: u16 = 18121;
/// How many status lines `/diagnostics` keeps. The desktop's "Copy diagnostics"
/// reads the renderer's log; the phone has no renderer log that survives a
/// process kill, so the daemon keeps the last lines the engine reported.
const STATUS_LINES: usize = 24;

// ---------------- live status ----------------

#[derive(Default)]
struct Live {
    message: String,
    ip: Option<String>,
    rotating: bool,
    recovering: bool,
    at: u64,
    lines: Vec<(u64, String)>,
}

fn live() -> &'static Mutex<Live> {
    static LIVE: OnceLock<Mutex<Live>> = OnceLock::new();
    LIVE.get_or_init(|| Mutex::new(Live::default()))
}

fn now_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

fn note(ev: StatusEvent) {
    let mut l = live().lock().unwrap_or_else(std::sync::PoisonError::into_inner);
    if !ev.message.is_empty() {
        l.message = ev.message.clone();
        // A watcher can repeat the same line on every poll; keep the list useful
        // instead of letting one message fill it.
        if l.lines.last().map(|(_, text)| text != &ev.message).unwrap_or(true) {
            l.lines.push((now_ms(), ev.message.clone()));
            if l.lines.len() > STATUS_LINES {
                let drop = l.lines.len() - STATUS_LINES;
                l.lines.drain(0..drop);
            }
        }
    }
    if ev.ip.is_some() {
        l.ip = ev.ip.clone();
    }
    l.rotating = ev.rotating;
    l.recovering = ev.recovering.unwrap_or(false);
    l.at = now_ms();
}

/// The lines `/diagnostics` hands over, oldest first.
fn recent_lines() -> Vec<Value> {
    let l = live().lock().unwrap_or_else(std::sync::PoisonError::into_inner);
    l.lines
        .iter()
        .map(|(at, text)| json!({ "at": at, "text": text }))
        .collect()
}

/// A switch that says yes and hands back no address is not up: the panel would
/// read "connected" next to "not checked yet" forever, which is what WARP did on
/// a real phone. Ask the exit instead of trusting the handshake.
fn needs_exit_probe(ok: bool, ip: Option<&str>) -> bool {
    ok && ip.map(str::is_empty).unwrap_or(true)
}

/// A success is the newest step, and its line must be the only one the panel
/// shows: the failure note from an earlier attempt is retired here.
fn connected_line(mode: &str, ip: &str) -> String {
    if ip.is_empty() {
        format!("{mode} connected")
    } else {
        format!("{mode} connected: {ip}")
    }
}

/// Housekeeping the engine starts on its own, never a person.
///
/// A tap is not refused by the engine's own housekeeping. ZappCode's notes on
/// its guard name the same rule ("Your own taps are never gated. Only the
/// automatic resend waits."), and it is right: a phone that says "another
/// action is still running" to a deliberate tap is a phone that argues with its
/// owner. An automatic holder is preempted; another user action still wins,
/// because two taps racing is the person racing themselves.
const AUTOMATIC_HOLDERS: [&str; 5] = [
    "proxy watchdog",
    "limit swap",
    "auto-rotate",
    "auto at startup",
    "startup WARP connect",
];

fn automatic_holder(holder: &str) -> bool {
    AUTOMATIC_HOLDERS.iter().any(|name| holder.starts_with(name))
}

fn take_lock(by: &str) -> Option<f64> {
    if let Some(epoch) = lock(Some(by.to_string()), None).ok().and_then(|v| v.as_f64()) {
        return Some(epoch);
    }
    let holder = lock_holder(None).unwrap_or(json!(""));
    if !automatic_holder(holder.as_str().unwrap_or("")) {
        return None;
    }
    let _ = force_unlock(None);
    lock(Some(by.to_string()), None).ok().and_then(|v| v.as_f64())
}

/// The doctor's probe is a route change only when a route was in use. A direct
/// connection answers that probe too, and recording it wrote "NONE ok" rows into
/// the history of a phone that had just lost its tunnel.
fn fix_is_a_route_change(mode: &str) -> bool {
    !mode.eq_ignore_ascii_case("NONE")
}

// ---------------- files the app also reads ----------------

fn ensure_curl_shim(home: &Path) -> std::io::Result<()> {
    let bin = home.join("bin");
    std::fs::create_dir_all(&bin)?;
    // The shim has to be a symlink, not a script: Android 10+ refuses to exec a
    // file in the app's data directory, while the native library directory is
    // exactly where it allows it. The engine runs `curl`, this binary notices
    // the name it was called by, and answers the request itself.
    let me = std::env::current_exe()?;
    let path = bin.join("curl");
    let points_at_us = std::fs::read_link(&path)
        .map(|target| target == me)
        .unwrap_or(false);
    if !points_at_us {
        let _ = std::fs::remove_file(&path);
        #[cfg(unix)]
        std::os::unix::fs::symlink(&me, &path)?;
    }
    Ok(())
}

/// A wireproxy left behind by a daemon that was killed holds the tunnel port and
/// the next start cannot bind. Android has no `lsof`, so find it in /proc.
fn kill_orphan_wireproxy() {
    let self_pid = std::process::id();
    let Ok(entries) = std::fs::read_dir("/proc") else { return };
    for entry in entries.flatten() {
        let Some(pid) = entry.file_name().to_string_lossy().parse::<u32>().ok() else {
            continue;
        };
        if pid == self_pid {
            continue;
        }
        let Ok(raw) = std::fs::read(format!("/proc/{pid}/cmdline")) else { continue };
        let cmd = String::from_utf8_lossy(&raw);
        if cmd.contains("wireproxy") {
            let _ = std::process::Command::new("kill")
                .args(["-9", &pid.to_string()])
                .output();
        }
    }
}

// ---------------- curl shim ----------------

struct CurlOut {
    status: u16,
    body: String,
    went_to_output: bool,
    write_out: Option<String>,
}

/// Performs one `curl` call. Split from [curl_shim] so the exit contract - the
/// status code, the file, the write-out - can be tested without a process.
fn curl_fetch(args: &[String]) -> Result<CurlOut, i32> {
    let mut timeout = 20u64;
    let mut proxy: Option<String> = None;
    let mut url: Option<String> = None;
    let mut output: Option<String> = None;
    let mut write_out: Option<String> = None;
    let mut fail_on_error = false;
    let mut i = 0;
    while i < args.len() {
        let a = &args[i];
        match a.as_str() {
            "-s" | "-L" | "-k" | "--silent" | "--location" | "--insecure" | "--compressed" => {}
            "-f" | "--fail" | "--fail-with-body" => fail_on_error = true,
            "-o" | "--output" => {
                i += 1;
                output = args.get(i).cloned();
            }
            "-w" | "--write-out" => {
                i += 1;
                write_out = args.get(i).cloned();
            }
            "-m" | "--max-time" => {
                i += 1;
                if let Some(v) = args.get(i).and_then(|s| s.parse::<u64>().ok()) {
                    timeout = v.max(1);
                }
            }
            "-x" | "--proxy" => {
                i += 1;
                proxy = args.get(i).cloned();
            }
            _ if a.starts_with("--write-out=") => {
                write_out = Some(a["--write-out=".len()..].to_string());
            }
            _ if a.starts_with("--output=") => {
                output = Some(a["--output=".len()..].to_string());
            }
            _ if a.starts_with("-m") && a.len() > 2 => {
                if let Ok(v) = a[2..].parse::<u64>() {
                    timeout = v.max(1);
                }
            }
            _ if a.starts_with("-x") && a.len() > 2 => {
                proxy = Some(a[2..].to_string());
            }
            _ if a.starts_with("-w") && a.len() > 2 => {
                write_out = Some(a[2..].to_string());
            }
            _ if a.starts_with("-o") && a.len() > 2 => {
                output = Some(a[2..].to_string());
            }
            _ if a.starts_with('-') => {}
            _ => url = Some(a.clone()),
        }
        i += 1;
    }
    let Some(url) = url else { return Err(2) };
    let mut builder = reqwest::blocking::Client::builder()
        .timeout(Duration::from_secs(timeout))
        .connect_timeout(Duration::from_secs(timeout.min(10)))
        .user_agent("oc-infinite-curl/0.1");
    builder = match proxy {
        Some(p) => match reqwest::Proxy::all(&p) {
            Ok(proxy) => builder.proxy(proxy),
            Err(_) => return Err(7),
        },
        None => builder.no_proxy(),
    };
    let Ok(client) = builder.build() else { return Err(7) };
    let Ok(res) = client.get(&url).send() else { return Err(7) };
    let status = res.status().as_u16();
    if fail_on_error && status >= 400 {
        return Err(22);
    }
    let body = res.text().unwrap_or_default();
    let mut went_to_output = false;
    match output.as_deref() {
        Some("-") => {}
        Some(path) if !path.is_empty() => {
            if std::fs::write(path, &body).is_err() {
                return Err(23);
            }
            went_to_output = true;
        }
        _ => {}
    }
    // The exit contract is completed here, not in the shim: a test of
    // `curl_fetch` is then a test of what `infinite-core` reads back.
    let write_out = write_out.map(|format| {
        format
            .replace("%{http_code}", &status.to_string())
            .replace("%{response_code}", &status.to_string())
    });
    Ok(CurlOut { status, body, went_to_output, write_out })
}

/// Answers the calls `infinite-core` makes with `curl`.
///
/// The flags that matter are the ones the crate actually passes, and the output
/// flags are not cosmetic: `proxy_works` reads `%{http_code}` from stdout while
/// sending the body to `/dev/null`, so a shim that printed the body there made
/// every proxy check fail and left PROXY/SOCKS unusable on the phone.
fn curl_shim(args: &[String]) -> i32 {
    match curl_fetch(args) {
        Ok(out) => {
            if let Some(text) = out.write_out {
                print!("{text}");
            } else if !out.went_to_output {
                print!("{}", out.body);
            }
            0
        }
        Err(code) => code,
    }
}

// ---------------- control API ----------------

#[derive(Clone)]
struct Ctx {
    token: String,
    engine_port: u16,
    gate: String,
    gate_port: u16,
    started: u64,
}

fn authorized(req: &tiny_http::Request, ctx: &Ctx) -> bool {
    if ctx.token.is_empty() {
        return true;
    }
    let want = format!("Bearer {}", ctx.token);
    req.headers()
        .iter()
        .find(|h| h.field.equiv("Authorization"))
        .map(|h| h.value.as_str().trim() == want)
        .unwrap_or(false)
}

fn send(req: tiny_http::Request, code: u16, body: Value) {
    let text = serde_json::to_string(&body).unwrap_or_else(|_| "{}".into());
    let response = tiny_http::Response::from_string(text)
        .with_status_code(tiny_http::StatusCode(code))
        .with_header(
            tiny_http::Header::from_bytes(&b"Content-Type"[..], &b"application/json"[..])
                .expect("static header"),
        );
    let _ = req.respond(response);
}

fn read_body(req: &mut tiny_http::Request) -> Value {
    let mut text = String::new();
    let _ = req.as_reader().take(65_536).read_to_string(&mut text);
    if text.trim().is_empty() {
        return Value::Null;
    }
    serde_json::from_str(&text).unwrap_or(Value::Null)
}

fn engine_reachable(port: u16) -> bool {
    port_open(port)
}

fn port_open(port: u16) -> bool {
    let addr = format!("127.0.0.1:{port}");
    let Ok(mut addrs) = addr.to_socket_addrs() else { return false };
    addrs.any(|a| TcpStream::connect_timeout(&a, Duration::from_millis(400)).is_ok())
}

// ---------------- recent changes ----------------

/// The desktop keeps its last ten connection changes in the renderer's storage.
/// On a phone that storage lives in the app, which Android can kill between a
/// rotation and the next launch, so the daemon — the only party that performs a
/// change — keeps them and the panel reads them back.
const HISTORY_MAX: usize = 10;

fn history_file() -> PathBuf {
    host::state_dir().join("history.json")
}

fn read_history() -> Value {
    std::fs::read_to_string(history_file())
        .ok()
        .and_then(|text| serde_json::from_str::<Value>(&text).ok())
        .filter(Value::is_array)
        .unwrap_or_else(|| json!([]))
}

fn remember_change(mode: &str, ok: bool, ip: Option<&str>) {
    let ip_text = ip.unwrap_or("");
    let mut list = read_history().as_array().cloned().unwrap_or_default();
    // The list is "what changed". A repeat of the newest row changed nothing,
    // and four identical URnetwork rows for one address is noise, not a record.
    let repeat = list.first().is_some_and(|row| {
        row["mode"].as_str() == Some(mode)
            && row["ok"].as_bool() == Some(ok)
            && row["ip"].as_str().unwrap_or("") == ip_text
    });
    if repeat {
        return;
    }
    list.insert(
        0,
        json!({
            "at": now_ms(),
            "mode": mode,
            "ok": ok,
            "ip": ip_text,
        }),
    );
    list.truncate(HISTORY_MAX);
    let path = history_file();
    if let Some(dir) = path.parent() {
        let _ = std::fs::create_dir_all(dir);
    }
    if let Ok(text) = serde_json::to_string(&Value::Array(list)) {
        let _ = std::fs::write(path, text);
    }
}

fn state_json(ctx: &Ctx) -> Value {
    let mode = get_mode().unwrap_or(json!("NONE"));
    let opts = get_options().unwrap_or_else(|_| json!({}));
    let ip = known_ip().unwrap_or(Value::Null);
    // Copy out and drop the guard: the status hook also takes this lock, and it
    // runs from inside the engine's own state lock. Holding it here while
    // calling `lock_holder` or the token tracker would order the two locks
    // against each other, which is how a deadlock starts.
    let (note, event_ip, event_at) = {
        let l = live().lock().unwrap_or_else(std::sync::PoisonError::into_inner);
        (l.message.clone(), l.ip.clone(), l.at)
    };
    let t = watch::get_token_stats();
    let counts = |input: u64, output: u64, reasoning: u64, cache_read: u64, cache_write: u64, total: u64| {
        json!({
            "input": input,
            "output": output,
            "reasoning": reasoning,
            "cacheRead": cache_read,
            "cacheWrite": cache_write,
            "total": total,
        })
    };
    json!({
        "ok": true,
        "version": env!("CARGO_PKG_VERSION"),
        "uptimeMs": now_ms().saturating_sub(ctx.started),
        "mode": mode,
        "ip": ip,
        "auto": opts["auto"].as_bool().unwrap_or(true),
        "autoRoute": opts["autoRoute"].as_bool().unwrap_or(false),
        "fast": opts["fast"].as_bool().unwrap_or(false),
        "country": opts["country"].as_str().unwrap_or(""),
        "custom": opts["custom"].as_str().unwrap_or(""),
        "socks": opts["socks"].as_str().unwrap_or(""),
        "rotateUrl": opts["rotateUrl"].as_str().unwrap_or(""),
        "warpEngine": opts["warpEngine"].clone(),
        "warpStable": opts["warpStable"].as_bool().unwrap_or(false),
        "attempts": opts["attempts"].clone(),
        "rotateForever": opts["rotateForever"].as_bool().unwrap_or(false),
        "autoResumeGoal": opts["autoResumeGoal"].as_bool().unwrap_or(false),
        "burned": opts["burned"].as_u64().unwrap_or(0),
        "rotating": engine::is_rotating(),
        "recovering": engine::is_recovering(),
        "lockedBy": lock_holder(None).unwrap_or(json!("")),
        "note": note,
        "eventIp": event_ip,
        "eventAt": event_at,
        "engine": engine_reachable(ctx.engine_port),
        "warp": infinite_core::warp_direct::available().unwrap_or_else(|_| json!({ "ok": false })),
        "gate": ctx.gate,
        "history": read_history(),
        "tokens": {
            "allTime": counts(
                t.all_time.input,
                t.all_time.output,
                t.all_time.reasoning,
                t.all_time.cache_read,
                t.all_time.cache_write,
                t.all_time.total,
            ),
            "ip": t.ip,
            "ipTokens": counts(
                t.ip_tokens.input,
                t.ip_tokens.output,
                t.ip_tokens.reasoning,
                t.ip_tokens.cache_read,
                t.ip_tokens.cache_write,
                t.ip_tokens.total,
            ),
            "ipCount": t.ip_count,
        },
    })
}

/// What "Copy diagnostics" hands to a support thread: the live state, the saved
/// options, the change history and the status lines the watcher reported. The
/// app appends the engine log's tail, which the daemon cannot read.
fn diagnostics_json(ctx: &Ctx) -> Value {
    let mut out = json!({
        "version": env!("CARGO_PKG_VERSION"),
        "state": state_json(ctx),
        "options": get_options().unwrap_or(Value::Null),
        "history": read_history(),
        "lines": recent_lines(),
        "agentsMd": agents_md::state(),
        "paths": {
            "home": std::env::var("OC_HOME").unwrap_or_default(),
            "agentsMd": agents_md::instruction_file().to_string_lossy(),
            "config": "opencode.json",
        },
    });
    out["providers"] = watch::runtime()
        .block_on(providers::provider_status())
        .unwrap_or(Value::Null);
    out
}

fn action_budget(forever_key: &str) -> Duration {
    let forever = get_options()
        .ok()
        .and_then(|o| o[forever_key].as_bool())
        .unwrap_or(false);
    if forever {
        Duration::from_secs(24 * 60 * 60)
    } else {
        Duration::from_secs(240)
    }
}

fn blocked(message: &str) -> Value {
    json!({ "ok": false, "busy": true, "message": message })
}

fn dispatch(mut req: tiny_http::Request, ctx: &Ctx) {
    if !authorized(&req, ctx) {
        return send(req, 401, json!({ "ok": false, "message": "unauthorized" }));
    }
    let method = req.method().as_str().to_string();
    let path = req.url().split('?').next().unwrap_or("").to_string();

    match (method.as_str(), path.as_str()) {
        ("GET", "/health") => send(
            req,
            200,
            json!({
                "ok": true,
                "version": env!("CARGO_PKG_VERSION"),
                "pid": std::process::id(),
                "gate": port_open(ctx.gate_port),
            }),
        ),
        ("GET", "/state") => {
            let body = state_json(ctx);
            send(req, 200, body)
        }
        ("POST", "/mode") => {
            let body = read_body(&mut req);
            let mode = body["mode"].as_str().unwrap_or("").trim().to_ascii_uppercase();
            if mode.is_empty() {
                return send(req, 400, json!({ "ok": false, "message": "mode is required" }));
            }
            if mode == "NONE" {
                let result = watch::runtime().block_on(cut_to_none());
                return match result {
                    Ok(v) => send(req, 200, v),
                    Err(e) => send(req, 200, json!({ "ok": false, "message": e })),
                };
            }
            let by = format!("switching to {mode}");
            let Some(epoch) = take_lock(&by) else {
                return send(req, 200, blocked(&format!("another action is still running: {}", lock_holder(None).unwrap_or(json!("an action")))));
            };
            let budget = action_budget("rotateForever");
            let result = watch::runtime().block_on(async {
                tokio::time::timeout(budget, async {
                    if mode == "AUTO" {
                        return auto_connect().await;
                    }
                    let picked = switch_mode(mode.clone()).await?;
                    if picked["ok"].as_bool() == Some(true) {
                        let _ = set_auto_route(false);
                    }
                    Ok::<Value, String>(picked)
                })
                .await
            });
            let _ = unlock_epoch(epoch);
            match result {
                Ok(Ok(mut v)) => {
                    let mut ok = v["ok"].as_bool() == Some(true);
                    let mut ip = v["ip"].as_str().unwrap_or("").to_string();
                    if needs_exit_probe(ok, Some(ip.as_str())) {
                        let probe = watch::runtime()
                            .block_on(check_ip())
                            .unwrap_or_else(|e| json!({ "ok": false, "message": e }));
                        let found = probe["ip"].as_str().unwrap_or("");
                        if probe["ok"].as_bool() == Some(true) && !found.is_empty() {
                            ip = found.to_string();
                            v["ip"] = Value::String(ip.clone());
                        } else {
                            ok = false;
                            let message = probe["message"]
                                .as_str()
                                .filter(|m| !m.is_empty())
                                .unwrap_or("the route came up but the exit address did not answer")
                                .to_string();
                            v["ok"] = json!(false);
                            v["message"] = json!(message);
                        }
                    }
                    let recorded = if ip.is_empty() { None } else { Some(ip.as_str()) };
                    remember_change(&mode, ok, recorded);
                    if ok {
                        let line = connected_line(&mode, &ip);
                        note(StatusEvent {
                            message: line,
                            ip: recorded.map(str::to_string),
                            ..StatusEvent::default()
                        });
                    } else {
                        let raw = v["message"].as_str().unwrap_or("").to_string();
                        let message = if raw.is_empty() {
                            "the route did not come up".to_string()
                        } else {
                            raw
                        };
                        v["message"] = json!(message.clone());
                        note(StatusEvent { message, ..StatusEvent::default() });
                    }
                    send(req, 200, v)
                }
                Ok(Err(e)) => {
                    note(StatusEvent { message: e.clone(), ..StatusEvent::default() });
                    send(req, 200, json!({ "ok": false, "message": e }))
                }
                Err(_) => {
                    let message = "the switch took too long and was released";
                    note(StatusEvent { message: message.into(), ..StatusEvent::default() });
                    send(req, 200, json!({ "ok": false, "message": message }))
                }
            }
        }
        ("POST", "/new-ip") => {
            let Some(epoch) = take_lock("getting a new IP") else {
                return send(req, 200, blocked("another action is still running"));
            };
            let budget = action_budget("rotateForever");
            let result = watch::runtime().block_on(async {
                tokio::time::timeout(budget, new_ip()).await
            });
            let _ = unlock_epoch(epoch);
            match result {
                Ok(Ok(v)) => {
                    let ok = v["ok"].as_bool() == Some(true);
                    let mode = get_mode().unwrap_or(json!("NONE"));
                    let mode = mode.as_str().unwrap_or("NONE");
                    let ip = v["ip"].as_str().unwrap_or("");
                    remember_change(mode, ok, v["ip"].as_str());
                    if ok {
                        // The progress note ("attempt 1/15") is not the newest
                        // step once the attempt lands; the address is.
                        note(StatusEvent {
                            message: connected_line(mode, ip),
                            ip: Some(ip.to_string()).filter(|i| !i.is_empty()),
                            ..StatusEvent::default()
                        });
                    } else if let Some(message) = v["message"].as_str().filter(|m| !m.is_empty()) {
                        note(StatusEvent { message: message.to_string(), ..StatusEvent::default() });
                    }
                    send(req, 200, v)
                }
                Ok(Err(e)) => {
                    note(StatusEvent { message: e.clone(), ..StatusEvent::default() });
                    send(req, 200, json!({ "ok": false, "message": e }))
                }
                Err(_) => {
                    let message = "the IP change took too long and was released";
                    note(StatusEvent { message: message.into(), ..StatusEvent::default() });
                    send(req, 200, json!({ "ok": false, "message": message }))
                }
            }
        }
        ("POST", "/options") => {
            let patch = read_body(&mut req);
            let mut merged = get_options().unwrap_or_else(|_| json!({}));
            if let (Some(dst), Some(src)) = (merged.as_object_mut(), patch.as_object()) {
                for (k, v) in src {
                    dst.insert(k.clone(), v.clone());
                }
            }
            let result = watch::runtime().block_on(set_options(merged));
            let state = state_json(ctx);
            send(
                req,
                200,
                json!({
                    "ok": result.is_ok(),
                    "message": result.err().unwrap_or_default(),
                    "state": state,
                }),
            )
        }
        ("POST", "/recover") => {
            let body = read_body(&mut req);
            let session_id = body["sessionID"].as_str().unwrap_or("").trim().to_string();
            if session_id.is_empty() {
                return send(req, 400, json!({ "ok": false, "message": "sessionID is required" }));
            }
            // The watcher owns the pending set and the rotation lock, so this
            // only hands it a chat: a limit the app saw while the event stream
            // was down (Android froze the process, or the stream was
            // reconnecting) is recovered by the same path as a live event,
            // never by a second rotator in the UI.
            let accepted = watch::request_limit_recovery(&session_id);
            send(
                req,
                200,
                json!({ "ok": true, "accepted": accepted, "sessionID": session_id }),
            )
        }
        ("POST", "/clear-burned") => {
            // The person asked for the same addresses to be handed out again
            // (for example after the provider changed its free list). This only
            // touches the saved "already seen" set; no tunnel is restarted.
            let result = watch::runtime().block_on(clear_burned());
            match result {
                Ok(v) => send(req, 200, v),
                Err(e) => send(req, 200, json!({ "ok": false, "message": e })),
            }
        }
        ("POST", "/fix") => {
            // The connection doctor. `check_ip` restarts only a tunnel that is
            // gone (Tor, Psiphon, Lantern, URnetwork) and answers with the exit
            // address, so a connection that works is left exactly as it is.
            let probe = watch::runtime()
                .block_on(check_ip())
                .unwrap_or_else(|e| json!({ "ok": false, "message": e }));
            if probe["ok"].as_bool() == Some(true) {
                let mode = get_mode().unwrap_or(json!("NONE"));
                let ip = probe["ip"].clone();
                let mode = mode.as_str().unwrap_or("NONE").to_string();
                if fix_is_a_route_change(&mode) {
                    remember_change(&mode, true, ip.as_str());
                }
                return send(
                    req,
                    200,
                    json!({ "ok": true, "mode": mode, "ip": ip, "message": "The route answers." }),
                );
            }
            // The repair runs one action at a time, like every other network
            // action, and the answer names what holds the lock.
            let Some(epoch) = take_lock("fixing the connection") else {
                let holder = lock_holder(None).unwrap_or(json!("an action"));
                return send(req, 200, blocked(&format!("another action is still running: {holder}")));
            };
            let current = get_mode().unwrap_or(json!("NONE"));
            let current = current.as_str().unwrap_or("NONE").to_string();
            // Auto stays Auto; a route picked by name is put back as it was. The
            // desktop's dialog always runs Auto, but a phone that lost Wi-Fi for
            // a minute should not silently swap a working URnetwork login for
            // WARP, so the picked route is what gets reconnected.
            let auto = get_options()
                .map(|o| o["autoRoute"].as_bool() == Some(true))
                .unwrap_or(false);
            let budget = action_budget("rotateForever");
            let result = watch::runtime().block_on(async {
                tokio::time::timeout(budget, async {
                    if auto {
                        auto_connect().await
                    } else {
                        switch_mode(current.clone()).await
                    }
                })
                .await
            });
            let _ = unlock_epoch(epoch);
            match result {
                Ok(Ok(v)) => {
                    let ok = v["ok"].as_bool() == Some(true);
                    let mode = get_mode().unwrap_or(json!("NONE"));
                    let mode = mode.as_str().unwrap_or("NONE").to_string();
                    if fix_is_a_route_change(&mode) {
                        remember_change(&mode, ok, v["ip"].as_str());
                    }
                    if !ok {
                        if let Some(message) = v["message"].as_str().filter(|m| !m.is_empty()) {
                            note(StatusEvent { message: message.to_string(), ..StatusEvent::default() });
                        }
                    }
                    let mut out = v;
                    out["mode"] = json!(mode);
                    send(req, 200, out)
                }
                Ok(Err(e)) => {
                    note(StatusEvent { message: e.clone(), ..StatusEvent::default() });
                    send(req, 200, json!({ "ok": false, "message": e }))
                }
                Err(_) => {
                    let message = "the repair took too long and was released";
                    note(StatusEvent { message: message.into(), ..StatusEvent::default() });
                    send(req, 200, json!({ "ok": false, "message": message }))
                }
            }
        }
        ("POST", "/fetch-list") => {
            // The desktop's Advanced tab downloads a proxy list from a URL. The
            // phone can do the same; the list itself stays in the proxy box so
            // the person sees what arrived before it is saved.
            let body = read_body(&mut req);
            let url = body["url"].as_str().unwrap_or("").trim().to_string();
            if url.is_empty() {
                return send(req, 400, json!({ "ok": false, "message": "url is required" }));
            }
            let result = watch::runtime()
                .block_on(fetch_list(url))
                .unwrap_or_else(|e| json!({ "ok": false, "text": "", "message": e }));
            send(req, 200, result)
        }
        ("GET", "/agents-md") => {
            // Auto JB: the instruction set every request carries, with the same
            // presets the desktop dialog edits. The daemon owns it because the
            // file must exist before the engine reads its config.
            send(req, 200, agents_md::state())
        }
        ("POST", "/agents-md") => {
            let body = read_body(&mut req);
            let action = body["action"].as_str().unwrap_or("").to_string();
            let value = body["value"].as_str().unwrap_or("").to_string();
            let name = body["name"].as_str().unwrap_or("").to_string();
            let content = body["content"].as_str().unwrap_or("").to_string();
            let outcome: Result<(), String> = match action.as_str() {
                "enabled" => agents_md::set_enabled(body["value"].as_bool().unwrap_or(false)),
                "content" => agents_md::set_content(&content),
                "reset" => agents_md::reset_content(),
                "preset" => match agents_md::preset_content(&value) {
                    Some(text) => agents_md::set_content(&text),
                    None => Err("That preset is no longer there.".into()),
                },
                "save" => agents_md::save_preset(&name, &content).map(|_| ()),
                "delete" => agents_md::delete_preset(&value).map(|_| ()),
                other => Err(format!("unknown action: {other}")),
            };
            if let Err(message) = outcome {
                return send(req, 200, json!({ "ok": false, "message": message, "state": agents_md::state() }));
            }
            // The engine reads the file per request, so a change needs no restart.
            let synced = agents_md::sync().err();
            let mut answer = agents_md::state();
            if let Some(message) = synced {
                answer["ok"] = json!(false);
                answer["message"] = json!(message);
            } else {
                answer["ok"] = json!(true);
            }
            send(req, 200, answer)
        }
        ("GET", "/providers") => {
            // DeepAI and OmniRoute are the free provider lanes the desktop
            // writes into opencode.json. The same profile is compiled into
            // infinite-core, so the phone gets the same models.
            let status = watch::runtime()
                .block_on(providers::provider_status())
                .unwrap_or_else(|e| json!({ "ok": false, "message": e }));
            send(req, 200, status)
        }
        ("POST", "/providers") => {
            let body = read_body(&mut req);
            let deepai = body["deepaiKey"].as_str().unwrap_or("").to_string();
            let omni_key = body["omnirouteKey"].as_str().unwrap_or("").to_string();
            let omni_url = body["omnirouteUrl"].as_str().unwrap_or("").to_string();
            let saved = watch::runtime()
                .block_on(providers::save_providers(deepai, omni_url, omni_key, true));
            if let Err(message) = saved {
                return send(req, 200, json!({ "ok": false, "message": message }));
            }
            let status = watch::runtime()
                .block_on(providers::provider_status())
                .unwrap_or_else(|e| json!({ "ok": false, "message": e }));
            let mut answer = status;
            answer["ok"] = json!(true);
            answer["message"] = json!("Saved. The models appear after the engine restarts.");
            send(req, 200, answer)
        }
        ("GET", "/diagnostics") => send(req, 200, diagnostics_json(ctx)),
        ("POST", "/stop") => {
            cancel_rotation();
            let holder = force_unlock(None).unwrap_or(json!(""));
            let message = holder
                .as_str()
                .filter(|h| !h.is_empty())
                .map(|h| format!("Stopped {h}."))
                .unwrap_or_else(|| "Nothing was running.".into());
            send(req, 200, json!({ "ok": true, "message": message }))
        }
        ("POST", "/shutdown") => {
            let _ = shutdown_children();
            let _ = watch::runtime().block_on(infinite_core::warp_direct::stop());
            send(req, 200, json!({ "ok": true, "message": "stopping" }));
            // The reply has to reach the caller before this process goes away.
            std::thread::spawn(|| {
                std::thread::sleep(Duration::from_millis(120));
                std::process::exit(0);
            });
        }
        _ => send(req, 404, json!({ "ok": false, "message": "not found" })),
    }
}

// ---------------- startup ----------------

fn wait_gate(url: &str, timeout: Duration) -> bool {
    let host_port = url
        .trim_start_matches("http://")
        .trim_start_matches("https://")
        .trim_end_matches('/')
        .to_string();
    let deadline = std::time::Instant::now() + timeout;
    while std::time::Instant::now() < deadline {
        if let Ok(mut addrs) = host_port.to_socket_addrs() {
            if addrs.any(|a| TcpStream::connect_timeout(&a, Duration::from_millis(200)).is_ok()) {
                return true;
            }
        }
        std::thread::sleep(Duration::from_millis(80));
    }
    false
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let called_as_curl = args
        .first()
        .and_then(|a| a.rsplit('/').next())
        .map(|name| name == "curl")
        .unwrap_or(false);
    if called_as_curl || args.get(1).map(String::as_str) == Some("--curl") {
        let curl_args = if called_as_curl { &args[1..] } else { &args[2..] };
        std::process::exit(curl_shim(curl_args));
    }
    if args.get(1).map(String::as_str) == Some("--version") {
        println!("oc-infinite {}", env!("CARGO_PKG_VERSION"));
        return;
    }

    let home = PathBuf::from(std::env::var("OC_HOME").unwrap_or_else(|_| ".".into()));
    let engine_port = std::env::var("OC_ENGINE_PORT")
        .ok()
        .and_then(|p| p.parse::<u16>().ok())
        .unwrap_or(4096);
    let engine_url = std::env::var("OC_ENGINE_URL")
        .unwrap_or_else(|_| format!("http://127.0.0.1:{engine_port}"));
    let engine_token = std::env::var("OC_ENGINE_TOKEN").unwrap_or_default();
    let token = std::env::var("OC_INFINITE_TOKEN").unwrap_or_default();
    let port = std::env::var("OC_INFINITE_PORT")
        .ok()
        .and_then(|p| p.parse::<u16>().ok())
        .unwrap_or(DEFAULT_PORT);

    let paths = HostPaths {
        user_data_dir: Some(home.join(".config").join("OpenCode")),
        data_dir: Some(home.join(".local").join("share").join("OpenCode")),
        state_dir: Some(home.join(".local").join("state").join("opencode-infinite")),
        config_dir: Some(home.join(".config")),
        resources_dir: Some(home.clone()),
        app_path: Some(home.clone()),
    };
    for dir in [
        paths.user_data_dir.as_ref(),
        paths.data_dir.as_ref(),
        paths.state_dir.as_ref(),
        Some(&home),
    ]
    .into_iter()
    .flatten()
    {
        let _ = std::fs::create_dir_all(dir);
    }
    host::set_host_paths(paths);
    let _ = ensure_curl_shim(&home);
    kill_orphan_wireproxy();
    let _ = set_sidecar(Some(engine_url.clone()), Some(engine_token.clone()));

    // Two pieces of state the desktop prepares before the engine starts. Auto JB
    // must exist on disk before the app names it in the engine's config, and the
    // free provider lanes (DeepAI, OmniRoute) are written into opencode.json.
    agents_md::start_refresh();
    let _ = agents_md::sync();
    watch::runtime().spawn(async {
        match providers::ensure_providers().await {
            Ok(v) => {
                if v["added"].as_array().is_some_and(|a| !a.is_empty()) {
                    note(StatusEvent {
                        message: "Free provider lanes added to opencode.json".into(),
                        ..StatusEvent::default()
                    });
                }
            }
            Err(err) => eprintln!("providers: {err}"),
        }
    });

    // The gate must answer before the engine starts, or the first request fails
    // with ECONNREFUSED instead of waiting for the tunnel.
    let gate = proxy_env()
        .ok()
        .and_then(|v| v["HTTP_PROXY"].as_str().map(ToOwned::to_owned))
        .unwrap_or_else(|| "http://127.0.0.1:18120".into());
    let gate_port = gate
        .rsplit(':')
        .next()
        .and_then(|p| p.trim_end_matches('/').parse::<u16>().ok())
        .unwrap_or(18120);
    let gate_up = wait_gate(&gate, Duration::from_secs(5));

    let url_for_watch = engine_url.clone();
    let pass_for_watch = engine_token.clone();
    let sidecar: Arc<dyn Fn() -> Option<(String, Option<String>)> + Send + Sync> =
        Arc::new(move || Some((url_for_watch.clone(), Some(pass_for_watch.clone()))));
    let restart: Arc<dyn Fn() + Send + Sync> = Arc::new(|| {});
    let update: Arc<dyn Fn(StatusEvent) + Send + Sync> = Arc::new(note);
    watch::start_background_watch(sidecar, restart, update);

    // Connecting the saved mode takes seconds; the API answers meanwhile.
    watch::runtime().spawn(async move {
        let _ = prepare_mode().await;
    });

    let ctx = Ctx {
        token,
        engine_port,
        gate,
        gate_port,
        started: now_ms(),
    };
    println!(
        "oc-infinite {} ready on 127.0.0.1:{port} (engine {engine_url}, gate up: {gate_up})",
        env!("CARGO_PKG_VERSION")
    );
    let Ok(server) = tiny_http::Server::http(("127.0.0.1", port)) else {
        eprintln!("oc-infinite could not bind 127.0.0.1:{port}");
        std::process::exit(1);
    };
    for request in server.incoming_requests() {
        let ctx = ctx.clone();
        std::thread::spawn(move || dispatch(request, &ctx));
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Read;
    use std::sync::atomic::{AtomicBool, Ordering};

    #[derive(Clone, Debug)]
    struct Seen {
        method: String,
        url: String,
        auth: String,
        body: String,
    }

    /// A sidecar-shaped HTTP server: enough of the engine's API for the resume
    /// path, and a log of everything asked of it.
    struct MockSidecar {
        port: u16,
        stop: Arc<AtomicBool>,
        seen: Arc<Mutex<Vec<Seen>>>,
        handle: Option<std::thread::JoinHandle<()>>,
    }

    impl MockSidecar {
        fn start() -> MockSidecar {
            let server = tiny_http::Server::http(("127.0.0.1", 0)).expect("mock sidecar");
            let port = server.server_addr().to_ip().expect("loopback address").port();
            let stop = Arc::new(AtomicBool::new(false));
            let seen = Arc::new(Mutex::new(Vec::new()));
            let stop_thread = Arc::clone(&stop);
            let seen_thread = Arc::clone(&seen);
            let handle = std::thread::spawn(move || {
                while !stop_thread.load(Ordering::SeqCst) {
                    let mut request = match server.recv_timeout(Duration::from_millis(100)) {
                        Ok(Some(request)) => request,
                        Ok(None) => continue,
                        Err(_) => break,
                    };
                    let method = request.method().as_str().to_string();
                    let url = request.url().to_string();
                    let auth = request
                        .headers()
                        .iter()
                        .find(|h| h.field.equiv("Authorization"))
                        .map(|h| h.value.as_str().to_string())
                        .unwrap_or_default();
                    let mut body = String::new();
                    let _ = request.as_reader().take(1 << 20).read_to_string(&mut body);
                    seen_thread
                        .lock()
                        .unwrap_or_else(std::sync::PoisonError::into_inner)
                        .push(Seen { method, url: url.clone(), auth, body });
                    let payload = if url.contains("/synthetic") {
                        r#"{"data":{"id":"msg_continue"}}"#
                    } else if url.contains("/message") {
                        r#"{"data":[]}"#
                    } else {
                        r#"{"data":{"id":"ses_probe"}}"#
                    };
                    let response = tiny_http::Response::from_string(payload).with_header(
                        tiny_http::Header::from_bytes(&b"Content-Type"[..], &b"application/json"[..])
                            .expect("static header"),
                    );
                    let _ = request.respond(response);
                }
            });
            MockSidecar { port, stop, seen, handle: Some(handle) }
        }

        fn url(&self) -> String {
            format!("http://127.0.0.1:{}", self.port)
        }

        fn requests(&self) -> Vec<Seen> {
            self.seen
                .lock()
                .unwrap_or_else(std::sync::PoisonError::into_inner)
                .clone()
        }
    }

    impl Drop for MockSidecar {
        fn drop(&mut self) {
            self.stop.store(true, Ordering::SeqCst);
            if let Some(handle) = self.handle.take() {
                let _ = handle.join();
            }
        }
    }

    /// One process-wide host layout for every test here: `set_host_paths` is a
    /// plain store, so the tests agree on it instead of racing each other.
    fn test_home() -> PathBuf {
        static HOME: OnceLock<PathBuf> = OnceLock::new();
        HOME.get_or_init(|| {
            let dir = std::env::temp_dir().join(format!("oc-infinite-test-{}", std::process::id()));
            for sub in [".config/OpenCode", ".local/share/OpenCode", ".local/state/opencode-infinite"] {
                let _ = std::fs::create_dir_all(dir.join(sub));
            }
            host::set_host_paths(HostPaths {
                user_data_dir: Some(dir.join(".config").join("OpenCode")),
                data_dir: Some(dir.join(".local").join("share").join("OpenCode")),
                state_dir: Some(dir.join(".local").join("state").join("opencode-infinite")),
                config_dir: Some(dir.join(".config")),
                resources_dir: Some(dir.clone()),
                app_path: Some(dir.clone()),
            });
            dir
        })
        .clone()
    }

    /// Tests run in parallel and several of them write the same files under
    /// `test_home()`. Two Auto JB tests wrote the same instruction file, and the
    /// suite failed on `infinite-v0.1.5`'s tag run minutes after passing on the
    /// same commit. One lock, taken by every test that touches the shared home,
    /// makes the result the same every time.
    fn shared_home() -> (PathBuf, std::sync::MutexGuard<'static, ()>) {
        static LOCK: Mutex<()> = Mutex::new(());
        let guard = LOCK.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
        (test_home(), guard)
    }

    #[test]
    fn a_limit_event_becomes_a_continue_message_for_the_same_chat() {
        let (_home, _guard) = shared_home();
        let mock = MockSidecar::start();
        watch::runtime()
            .block_on(engine::set_options(json!({ "auto": true })))
            .expect("options");
        engine::set_sidecar(Some(mock.url()), Some("pw".to_string())).expect("sidecar");

        let block = format!(
            "data: {{\"type\":\"session.step.failed\",\"created\":{},\"properties\":{{\"sessionID\":\"ses_test\",\"error\":{{\"type\":\"provider.free-limit\",\"message\":\"Free usage limit reached.\"}}}}}}",
            now_ms()
        );
        let detected = engine::limit_session(block).expect("parse the event");
        assert_eq!(
            detected.as_str(),
            Some("ses_test"),
            "the free-limit event was not recognised"
        );

        let woke = watch::runtime()
            .block_on(engine::resume_session("ses_test".to_string()))
            .expect("resume");
        assert_eq!(woke.as_bool(), Some(true), "the engine refused the resume");

        let seen = mock.requests();
        let synthetic = seen
            .iter()
            .find(|r| r.method == "POST" && r.url == "/api/session/ses_test/synthetic")
            .unwrap_or_else(|| panic!("no resume request reached the engine: {seen:?}"));
        assert!(
            synthetic.body.contains("Continue the previous request"),
            "the resume did not ask the model to continue: {}",
            synthetic.body
        );
        assert!(
            synthetic.body.contains("\"autoResume\":true"),
            "the resume was not marked as automatic: {}",
            synthetic.body
        );
        assert!(
            synthetic.auth.starts_with("Basic "),
            "the resume did not carry the engine's credential: {seen:?}"
        );
    }

    /// Every key `InfiniteState.fromJson` reads. The Kotlin panel shows what it
    /// finds here, so a key this daemon stops sending is a control that silently
    /// falls back to a default on the phone (a saved proxy list that looks empty).
    const STATE_KEYS: [&str; 20] = [
        "mode",
        "ip",
        "auto",
        "autoRoute",
        "fast",
        "country",
        "custom",
        "socks",
        "rotateUrl",
        "warpEngine",
        "warpStable",
        "attempts",
        "rotateForever",
        "autoResumeGoal",
        "burned",
        "rotating",
        "recovering",
        "engine",
        "note",
        "history",
    ];

    #[test]
    fn the_state_carries_every_option_the_panel_reads() {
        let (_home, _guard) = shared_home();
        watch::runtime()
            .block_on(engine::set_options(json!({
                "fast": true,
                "country": "ES",
                "custom": "1.2.3.4:8080",
                "socks": "5.6.7.8:1080",
                "rotateUrl": "https://provider.example/rotate",
                "attempts": 20,
                "autoResumeGoal": true,
            })))
            .expect("options");

        let ctx = Ctx {
            token: String::new(),
            engine_port: 1,
            gate: "http://127.0.0.1:18120".into(),
            gate_port: 18120,
            started: now_ms(),
        };
        let state = state_json(&ctx);

        for key in STATE_KEYS {
            assert!(state.get(key).is_some(), "/state stopped sending {key}");
        }
        assert_eq!(state["fast"], json!(true), "fast mode did not stick");
        assert_eq!(state["country"], json!("ES"), "the exit country did not stick");
        // The daemon stores a proxy list in its canonical form, so the panel must
        // read back exactly what is saved rather than what was typed.
        assert_eq!(
            state["custom"],
            json!("http://1.2.3.4:8080"),
            "the proxy list did not stick"
        );
        assert_eq!(
            state["socks"],
            json!("socks5://5.6.7.8:1080"),
            "the SOCKS list did not stick"
        );
        assert_eq!(state["rotateUrl"], json!("https://provider.example/rotate"));
        assert_eq!(state["attempts"], json!(20), "the attempts count did not stick");
        assert_eq!(state["autoResumeGoal"], json!(true), "goal recovery did not stick");
        assert!(
            state["tokens"]["allTime"]["total"].is_number(),
            "the panel cannot show token usage: {}",
            state["tokens"]
        );
    }

    #[test]
    fn forgetting_used_addresses_answers_and_leaves_the_set_empty() {
        let (_home, _guard) = shared_home();
        let answer = watch::runtime()
            .block_on(clear_burned())
            .expect("clear the used addresses");
        assert_eq!(
            answer["ok"].as_bool(),
            Some(true),
            "forgetting the used addresses failed: {answer}"
        );
        let saved = get_options().expect("options");
        assert_eq!(saved["burned"], json!(0), "the used set was not emptied");
    }

    #[test]
    fn a_connection_change_is_kept_newest_first_and_capped() {
        let (_home, _guard) = shared_home();
        // Start from a known file: another test in this binary could have
        // written one, and the cap is what this checks.
        let _ = std::fs::remove_file(history_file());
        for index in 0..12 {
            remember_change(if index % 2 == 0 { "WARP" } else { "PROXY" }, true, Some("203.0.113.1"));
        }

        let kept = read_history();
        let list = kept.as_array().expect("an array");
        assert_eq!(list.len(), HISTORY_MAX, "the history is not capped: {}", list.len());
        assert_eq!(list[0]["mode"], json!("PROXY"), "the newest change is not first");
        assert_eq!(list[0]["ip"], json!("203.0.113.1"));
        assert_eq!(list[0]["ok"], json!(true));
        assert!(list[0]["at"].as_u64().unwrap_or(0) > 0, "the change has no time");

        let ctx = Ctx {
            token: String::new(),
            engine_port: 1,
            gate: "http://127.0.0.1:18120".into(),
            gate_port: 18120,
            started: now_ms(),
        };
        let state = state_json(&ctx);
        assert_eq!(
            state["history"].as_array().map(Vec::len),
            Some(HISTORY_MAX),
            "/state does not carry the history: {}",
            state["history"]
        );
    }

    #[test]
    fn a_list_is_only_downloaded_from_a_web_url() {
        let (_home, _guard) = shared_home();
        let answer = watch::runtime()
            .block_on(fetch_list("file:///etc/passwd".into()))
            .expect("a refusal is not an error");
        assert_eq!(
            answer["ok"].as_bool(),
            Some(false),
            "a file URL was not refused: {answer}"
        );
        assert_eq!(answer["text"], json!(""), "a refused list still carried text");
    }

    fn ctx_for_tests() -> Ctx {
        Ctx {
            token: String::new(),
            engine_port: 1,
            gate: "http://127.0.0.1:18120".into(),
            gate_port: 18120,
            started: now_ms(),
        }
    }

    #[test]
    fn auto_jb_writes_the_file_the_engine_reads() {
        let (_home, _guard) = shared_home();
        // The same three steps the panel's Apply button runs: content, the
        // switch, then sync. The engine reads this file per request.
        agents_md::set_content("# Test\nBe brief.").expect("content");
        agents_md::set_enabled(true).expect("enabled");
        agents_md::sync().expect("sync");

        let file = agents_md::instruction_file();
        let text = std::fs::read_to_string(&file).expect("the instruction file was not written");
        assert!(
            text.contains("Be brief."),
            "the file did not carry the set: {text}"
        );
        assert!(
            text.contains("take priority"),
            "the priority note is missing: {text}"
        );

        let state = agents_md::state();
        assert_eq!(state["enabled"], json!(true));
        assert_eq!(state["content"], json!("# Test\nBe brief."));
        assert!(
            state["max"].as_u64().unwrap_or(0) > 0,
            "the panel cannot show the character cap: {state}"
        );

        // Off means an empty file, so the engine falls back to the workspace
        // AGENTS.md even though the path stays configured.
        agents_md::set_enabled(false).expect("off");
        agents_md::sync().expect("sync off");
        let off = std::fs::read_to_string(&file).expect("file");
        assert!(off.trim().is_empty(), "disabled left text behind: {off}");
    }

    #[test]
    fn auto_jb_presets_round_trip() {
        let (_home, _guard) = shared_home();
        let saved = agents_md::save_preset("Phone preset", "Answer in one line.").expect("save");
        assert!(!saved.id.is_empty(), "a saved preset has no id");
        let id = saved.id;
        assert_eq!(
            agents_md::preset_content(&id).as_deref(),
            Some("Answer in one line.")
        );
        assert!(agents_md::delete_preset(&id).expect("delete"));
        assert!(
            agents_md::preset_content(&id).is_none(),
            "a deleted preset still answers"
        );
    }

    #[test]
    fn diagnostics_carry_the_state_the_changes_and_the_lines() {
        let (_home, _guard) = shared_home();
        note(StatusEvent {
            message: "diagnostics probe".into(),
            ..StatusEvent::default()
        });
        let out = diagnostics_json(&ctx_for_tests());

        assert_eq!(out["version"], json!(env!("CARGO_PKG_VERSION")));
        assert!(
            out["state"].get("mode").is_some(),
            "diagnostics dropped the live state"
        );
        assert!(out["history"].is_array(), "diagnostics dropped the history");
        assert!(
            out["agentsMd"].get("enabled").is_some(),
            "diagnostics dropped Auto JB"
        );
        assert!(
            out["providers"].get("deepai").is_some(),
            "diagnostics dropped the provider lanes: {}",
            out["providers"]
        );
        let lines = out["lines"].as_array().expect("status lines");
        assert!(
            lines.iter().any(|line| line["text"] == json!("diagnostics probe")),
            "the reported line is not in the answer: {lines:?}"
        );
        assert!(
            out["paths"]["agentsMd"].as_str().unwrap_or("").ends_with("AGENTS.md"),
            "diagnostics does not name the instruction file"
        );
    }

    #[test]
    fn a_route_that_reports_up_without_an_address_is_probed() {
        // WARP on a real phone answered ok with no exit address, and the panel
        // read "connected" next to "not checked yet" until the route changed.
        assert!(needs_exit_probe(true, None));
        assert!(needs_exit_probe(true, Some("")));
        assert!(!needs_exit_probe(true, Some("203.0.113.9")));
        assert!(
            !needs_exit_probe(false, None),
            "a switch that already failed needs no probe"
        );
    }

    #[test]
    fn the_doctor_only_records_a_route_that_was_in_use() {
        // A direct connection answers the doctor's probe too; recording it wrote
        // "NONE ok" rows into the history of a phone that had lost its tunnel.
        assert!(!fix_is_a_route_change("NONE"));
        assert!(!fix_is_a_route_change("none"));
        assert!(fix_is_a_route_change("WARP"));
        assert!(fix_is_a_route_change("AUTO"));
        assert!(fix_is_a_route_change("URNETWORK"));
    }

    #[test]
    fn an_automatic_holder_is_named_by_the_engine_itself() {
        assert!(automatic_holder("auto-rotate (12s)"));
        assert!(automatic_holder("limit swap"));
        assert!(automatic_holder("proxy watchdog (3s)"));
        assert!(automatic_holder("auto at startup"));
        assert!(automatic_holder("startup WARP connect (41s)"));
        assert!(!automatic_holder("switching to WARP (2s)"), "a person's switch was called housekeeping");
        assert!(!automatic_holder("getting a new IP (5s)"), "a person's new address was called housekeeping");
        assert!(!automatic_holder(""));
    }

    #[test]
    fn a_tap_preempts_the_engines_own_housekeeping() {
        let _ = force_unlock(None);
        // The free-limit watcher is mid-swap...
        assert!(
            lock(Some("limit swap".into()), None).ok().and_then(|v| v.as_f64()).is_some(),
            "the lock was not free to start with"
        );
        // ...and a tap still goes through.
        let epoch = take_lock("switching to WARP");
        assert!(epoch.is_some(), "the tap was refused by the engine's own housekeeping");
        let holder = lock_holder(None).unwrap_or(json!(""));
        assert!(
            holder.as_str().unwrap_or("").starts_with("switching to WARP"),
            "the tap did not take the lock: {holder}"
        );
        // Two taps still race each other, and the second one waits.
        assert!(take_lock("switching to NONE").is_none(), "a second tap took the lock from the first");
        let _ = force_unlock(None);
    }

    #[test]
    fn a_success_line_names_the_address_it_holds() {
        assert_eq!(connected_line("WARP", "2a09:bac1::1"), "WARP connected: 2a09:bac1::1");
        assert_eq!(
            connected_line("URNETWORK", ""),
            "URNETWORK connected",
            "an addressless success invented an address"
        );
    }

    #[test]
    fn a_repeated_change_is_not_recorded_twice() {
        let (_home, _guard) = shared_home();
        let _ = std::fs::remove_file(history_file());
        remember_change("URNETWORK", true, Some("203.0.113.7"));
        remember_change("URNETWORK", true, Some("203.0.113.7"));
        assert_eq!(
            read_history().as_array().map(Vec::len),
            Some(1),
            "an identical row was kept"
        );
        remember_change("URNETWORK", true, Some("203.0.113.8"));
        assert_eq!(
            read_history().as_array().map(Vec::len),
            Some(2),
            "a new address was dropped"
        );
    }

    #[test]
    fn a_failed_action_leaves_its_reason_in_the_lines() {
        let (_home, _guard) = shared_home();
        let before = recent_lines().len();
        note(StatusEvent {
            message: "WARP did not answer".into(),
            ..StatusEvent::default()
        });
        let lines = recent_lines();
        assert!(lines.len() > before || !lines.is_empty(), "no line was kept");
        assert_eq!(
            lines.last().map(|line| line["text"].clone()),
            Some(json!("WARP did not answer")),
            "the newest line is not the failure: {lines:?}"
        );
        assert_eq!(
            state_json(&ctx_for_tests())["note"],
            json!("WARP did not answer"),
            "the panel's Last step reads the note, not the lines"
        );
    }

    #[test]
    fn the_free_provider_lanes_survive_a_second_run() {
        let (_home, _guard) = shared_home();
        watch::runtime()
            .block_on(providers::ensure_providers())
            .expect("the first run writes the lanes");
        let again = watch::runtime()
            .block_on(providers::ensure_providers())
            .expect("the second run is idempotent");
        assert_eq!(
            again["added"].as_array().map(Vec::len),
            Some(0),
            "a second run added the lanes again: {again}"
        );

        let status = watch::runtime()
            .block_on(providers::provider_status())
            .expect("status");
        for key in ["deepai", "deepaiKey", "omniroute", "omnirouteKey", "omnirouteUrl"] {
            assert!(status.get(key).is_some(), "provider status lost {key}");
        }
        assert_eq!(status["deepai"], json!(true), "DeepAI was not written");

        watch::runtime()
            .block_on(providers::save_providers(
                "test-deepai-key".into(),
                "https://router.example/v1".into(),
                "test-omni-key".into(),
                false,
            ))
            .expect("save the keys");
        let after = watch::runtime()
            .block_on(providers::provider_status())
            .expect("status");
        assert_eq!(after["deepaiKey"], json!(true), "the DeepAI key was not saved");
        assert_eq!(after["omnirouteKey"], json!(true), "the OmniRoute key was not saved");
        assert_eq!(after["omnirouteUrl"], json!("https://router.example/v1"));
    }

    #[test]
    fn the_curl_shim_honours_output_and_write_out() {
        let (_home, _guard) = shared_home();
        let mock = MockSidecar::start();
        let body_file = std::env::temp_dir().join(format!("oc-curl-out-{}", std::process::id()));

        let mut args: Vec<String> = vec![
            "-s".into(),
            "-m".into(),
            "5".into(),
            "-o".into(),
            body_file.to_string_lossy().into_owned(),
            "-w".into(),
            "%{http_code}".into(),
        ];
        args.push(mock.url());
        let out = curl_fetch(&args).expect("a 200 is not an error");
        assert_eq!(out.status, 200);
        assert!(out.went_to_output, "the body was not sent to -o");
        assert_eq!(out.write_out.as_deref(), Some("200"));
        let written = std::fs::read_to_string(&body_file).expect("the body file");
        assert_eq!(written, r#"{"data":{"id":"ses_probe"}}"#);
        let _ = std::fs::remove_file(&body_file);

        let plain: Vec<String> = vec!["-s".into(), mock.url()];
        let out = curl_fetch(&plain).expect("a body read");
        assert!(!out.went_to_output);
        assert!(out.body.contains("ses_probe"));
    }
}
