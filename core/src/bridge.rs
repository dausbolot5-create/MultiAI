use crate::{parse, Proxy};
use jni::objects::{JObject, JString};
use jni::sys::{jint, jstring};
use jni::JNIEnv;
use std::io::{self, Read, Write};
use std::net::{Shutdown, TcpListener, TcpStream, ToSocketAddrs};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::Duration;

static LAST_ERROR: Mutex<String> = Mutex::new(String::new());

fn err(message: impl Into<String>) -> io::Error {
    io::Error::new(io::ErrorKind::Other, message.into())
}

fn start(proxy: Proxy, token: &str) -> io::Result<u16> {
    let expected = format!("Basic {}", base64(format!("musefid:{token}").as_bytes()));
    let listener = TcpListener::bind("127.0.0.1:0")?;
    let port = listener.local_addr()?.port();
    let shared = Arc::new((proxy, expected));
    thread::spawn(move || {
        for client in listener.incoming().flatten() {
            let shared = shared.clone();
            thread::spawn(move || handle(client, &shared.0, &shared.1));
        }
    });
    Ok(port)
}

fn read_head(s: &mut TcpStream) -> io::Result<String> {
    let (mut buf, mut byte) = (Vec::new(), [0u8]);
    while !buf.ends_with(b"\r\n\r\n") {
        if buf.len() > 16384 {
            return Err(err("header terlalu panjang"));
        }
        s.read_exact(&mut byte)?;
        buf.push(byte[0]);
    }
    Ok(String::from_utf8_lossy(&buf).into_owned())
}

fn handle(mut client: TcpStream, proxy: &Proxy, expected: &str) -> io::Result<()> {
    client.set_read_timeout(Some(Duration::from_secs(30)))?;
    let head = read_head(&mut client)?;
    client.set_read_timeout(None)?;
    let authorized = head.lines().filter_map(|l| l.split_once(':')).any(|(name, value)| {
        name.eq_ignore_ascii_case("proxy-authorization") && value.trim() == expected
    });
    if !authorized {
        return client.write_all(b"HTTP/1.1 407 Proxy Authentication Required\r\nProxy-Authenticate: Basic realm=\"musefid\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
    }
    let mut words = head.split_whitespace();
    if words.next() != Some("CONNECT") {
        return client.write_all(b"HTTP/1.1 501 Not Implemented\r\nContent-Length: 0\r\n\r\n");
    }
    let target = words.next().ok_or_else(|| err("target kosong"))?;
    let mut server = match connect(proxy, target) {
        Ok(s) => s,
        Err(e) => {
            if let Ok(mut last) = LAST_ERROR.lock() {
                *last = e.to_string();
            }
            return client.write_all(b"HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n");
        }
    };
    client.write_all(b"HTTP/1.1 200 Connection Established\r\n\r\n")?;
    let (mut from, mut to) = (client.try_clone()?, server.try_clone()?);
    thread::spawn(move || {
        let _ = io::copy(&mut from, &mut to);
        let _ = to.shutdown(Shutdown::Write);
    });
    let _ = io::copy(&mut server, &mut client);
    client.shutdown(Shutdown::Both)
}

fn connect(p: &Proxy, target: &str) -> io::Result<TcpStream> {
    let timeout = Duration::from_secs(15);
    let mut s = (p.host.as_str(), p.port)
        .to_socket_addrs()?
        .find_map(|a| TcpStream::connect_timeout(&a, timeout).ok())
        .ok_or_else(|| err("Proxy tidak bisa dihubungi"))?;
    s.set_read_timeout(Some(timeout))?;
    if p.scheme == "socks5" {
        socks5(&mut s, p, target)?;
    } else {
        http(&mut s, p, target)?;
    }
    s.set_read_timeout(None)?;
    Ok(s)
}

fn http(s: &mut TcpStream, p: &Proxy, target: &str) -> io::Result<()> {
    let mut request = format!("CONNECT {target} HTTP/1.1\r\nHost: {target}\r\n");
    if !p.user.is_empty() {
        let auth = base64(format!("{}:{}", p.user, p.pass).as_bytes());
        request += &format!("Proxy-Authorization: Basic {auth}\r\n");
    }
    request += "\r\n";
    s.write_all(request.as_bytes())?;
    let reply = read_head(s)?;
    let status = reply.lines().next().unwrap_or("");
    if status.split_whitespace().nth(1) == Some("200") {
        Ok(())
    } else {
        Err(err(format!("Proxy menolak: {status}")))
    }
}

fn socks5(s: &mut TcpStream, p: &Proxy, target: &str) -> io::Result<()> {
    let (host, port) = target.rsplit_once(':').ok_or_else(|| err("target salah"))?;
    let port: u16 = port.parse().map_err(|_| err("port salah"))?;
    let host = host.trim_start_matches('[').trim_end_matches(']');
    let method: u8 = if p.user.is_empty() { 0 } else { 2 };
    s.write_all(&[5, 1, method])?;
    let mut reply = [0u8; 2];
    s.read_exact(&mut reply)?;
    if reply != [5, method] {
        return Err(err("SOCKS5: cara login ditolak"));
    }
    if method == 2 {
        let mut auth = vec![1, p.user.len() as u8];
        auth.extend(p.user.as_bytes());
        auth.push(p.pass.len() as u8);
        auth.extend(p.pass.as_bytes());
        s.write_all(&auth)?;
        s.read_exact(&mut reply)?;
        if reply[1] != 0 {
            return Err(err("SOCKS5: username/password salah"));
        }
    }
    let mut request = vec![5, 1, 0, 3, host.len() as u8];
    request.extend(host.as_bytes());
    request.extend(port.to_be_bytes());
    s.write_all(&request)?;
    let mut head = [0u8; 4];
    s.read_exact(&mut head)?;
    if head[1] != 0 {
        return Err(err(format!("SOCKS5 gagal, kode {}", head[1])));
    }
    let length = match head[3] {
        1 => 4,
        4 => 16,
        3 => {
            let mut n = [0u8];
            s.read_exact(&mut n)?;
            n[0] as usize
        }
        _ => return Err(err("SOCKS5: balasan tidak dikenal")),
    };
    s.read_exact(&mut vec![0; length + 2])
}

fn base64(data: &[u8]) -> String {
    const T: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::new();
    for c in data.chunks(3) {
        let n = c.iter().enumerate().fold(0u32, |n, (i, b)| n | ((*b as u32) << (16 - 8 * i)));
        for i in 0..4 {
            out.push(if i <= c.len() { T[(n >> (18 - 6 * i)) as usize & 63] as char } else { '=' });
        }
    }
    out
}

#[no_mangle]
pub extern "system" fn Java_com_musefid_app_Core_startBridge<'a>(
    mut env: JNIEnv<'a>,
    _this: JObject<'a>,
    line: JString<'a>,
    token: JString<'a>,
) -> jint {
    let input: String = match env.get_string(&line) {
        Ok(s) => s.into(),
        Err(_) => return 0,
    };
    let token: String = match env.get_string(&token) {
        Ok(s) => s.into(),
        Err(_) => return 0,
    };
    parse(&input).and_then(|p| start(p, &token).ok()).map_or(0, jint::from)
}

#[no_mangle]
pub extern "system" fn Java_com_musefid_app_Core_lastError<'a>(
    env: JNIEnv<'a>,
    _this: JObject<'a>,
) -> jstring {
    let message = LAST_ERROR.lock().map(|mut m| std::mem::take(&mut *m)).unwrap_or_default();
    env.new_string(message)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[cfg(test)]
mod tests {
    #[test]
    fn base64_padding() {
        assert_eq!(super::base64(b"a"), "YQ==");
        assert_eq!(super::base64(b"ab"), "YWI=");
        assert_eq!(super::base64(b"abc"), "YWJj");
    }
}
