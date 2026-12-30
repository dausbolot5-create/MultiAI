mod bridge;
use jni::objects::{JObject, JString};
use jni::sys::jstring;
use jni::JNIEnv;

#[derive(Debug, PartialEq)]
pub struct Proxy {
    pub scheme: &'static str,
    pub host: String,
    pub port: u16,
    pub user: String,
    pub pass: String,
}

/// Format: host:port, host:port:user:pass, user:pass@host:port,
/// dengan awalan opsional http:// atau socks5://
pub fn parse(line: &str) -> Option<Proxy> {
    let line = line.trim();
    let (scheme, rest) = match line.split_once("://") {
        Some((s, r)) => match s.to_ascii_lowercase().as_str() {
            "http" => ("http", r),
            "socks5" => ("socks5", r),
            _ => return None,
        },
        None => ("http", line),
    };
    let (auth, addr) = match rest.rsplit_once('@') {
        Some((a, h)) => (Some(a.split_once(':')?), h),
        None => (None, rest),
    };
    let mut parts = addr.splitn(4, ':');
    let host = parts.next()?;
    let port: u16 = parts.next()?.parse().ok()?;
    let (user, pass) = match (auth, parts.next(), parts.next()) {
        (Some(a), None, None) => a,
        (None, Some(u), Some(p)) => (u, p),
        (None, None, None) => ("", ""),
        _ => return None,
    };
    if host.is_empty() || port == 0 || [host, user, pass].iter().any(|v| v.len() > 255) {
        return None;
    }
    Some(Proxy {
        scheme,
        host: host.into(),
        port,
        user: user.into(),
        pass: pass.into(),
    })
}

#[no_mangle]
pub extern "system" fn Java_com_musefid_app_Core_parseProxy<'a>(
    mut env: JNIEnv<'a>,
    _this: JObject<'a>,
    line: JString<'a>,
) -> jstring {
    let input: String = match env.get_string(&line) {
        Ok(s) => s.into(),
        Err(_) => String::new(),
    };
    let out = parse(&input)
        .map(|p| format!("{} {}:{}", p.scheme, p.host, p.port))
        .unwrap_or_default();
    env.new_string(out)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[cfg(test)]
mod tests {
    use super::parse;

    #[test]
    fn formats() {
        assert_eq!(parse("socks5://h:1080").unwrap().scheme, "socks5");
        assert_eq!(parse("h:80:u:p:x").unwrap().pass, "p:x");
        assert_eq!(parse("u:p@h:80").unwrap().user, "u");
        assert!(parse("h:0").is_none());
        assert!(parse("h:80:u").is_none());
    }
}
