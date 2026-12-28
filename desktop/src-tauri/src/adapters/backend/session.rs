//! The desktop speaks only to the fixed LifePilot origin. Never forward unrelated
//! cookies, response attributes or a session identifier to the WebView.
use super::Result;
use reqwest::{
    header::{HeaderMap, HeaderValue, COOKIE, SET_COOKIE},
    RequestBuilder, Response,
};

pub(super) struct SessionCookie(HeaderValue);

impl SessionCookie {
    pub(super) fn login(headers: &HeaderMap) -> Result<Self> {
        Self::read(headers)?.ok_or("UNAVAILABLE")
    }

    fn read(headers: &HeaderMap) -> Result<Option<Self>> {
        let mut latest = None;
        for header in headers.get_all(SET_COOKIE) {
            let Some(pair) = header.to_str().ok().and_then(|line| line.split(';').next()) else {
                continue;
            };
            if let Some(id) = pair.trim().strip_prefix("JSESSIONID=") {
                latest = Some(id);
            }
        }
        let Some(id) = latest else { return Ok(None) };
        if id.is_empty() {
            return Err("UNAUTHENTICATED");
        }
        let mut value =
            HeaderValue::from_str(&format!("JSESSIONID={id}")).map_err(|_| "UNAVAILABLE")?;
        value.set_sensitive(true);
        Ok(Some(Self(value)))
    }

    pub(super) fn attach(&self, request: RequestBuilder) -> RequestBuilder {
        request.header(COOKIE, self.0.clone())
    }

    /// The server may rotate the session even on a rejected edit. Capture its
    /// replacement before interpreting the response status or reading the body.
    pub(super) async fn send(&mut self, request: RequestBuilder) -> Result<Response> {
        let response = self
            .attach(request)
            .send()
            .await
            .map_err(|_| "UNAVAILABLE")?;
        if let Some(next) = Self::read(response.headers())? {
            *self = next;
        }
        Ok(response)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn retains_only_the_latest_session_and_marks_it_sensitive() -> Result<()> {
        let mut headers = HeaderMap::new();
        headers.append(SET_COOKIE, HeaderValue::from_static("locale=en"));
        assert!(SessionCookie::read(&headers)?.is_none());
        headers.append(
            SET_COOKIE,
            HeaderValue::from_static("JSESSIONID=old; Path=/"),
        );
        headers.append(
            SET_COOKIE,
            HeaderValue::from_static("JSESSIONID=current; HttpOnly; SameSite=Strict"),
        );
        headers.append(SET_COOKIE, HeaderValue::from_static("theme=dark"));
        let cookie = SessionCookie::login(&headers)?;
        assert!(cookie.0.is_sensitive());
        assert!(cookie.0 == "JSESSIONID=current");
        headers.append(
            SET_COOKIE,
            HeaderValue::from_static("JSESSIONID=; Max-Age=0"),
        );
        assert!(matches!(
            SessionCookie::read(&headers),
            Err("UNAUTHENTICATED")
        ));
        Ok(())
    }

    #[test]
    fn list_then_create_and_retry_use_the_rotated_session(
    ) -> std::result::Result<(), Box<dyn std::error::Error>> {
        use std::{
            io::{BufRead, BufReader, Write},
            net::TcpListener,
            time::Duration,
        };
        let listener = TcpListener::bind("127.0.0.1:0")?;
        let url = format!("http://{}/api/v1/tasks", listener.local_addr()?);
        let server = std::thread::spawn(move || -> std::io::Result<()> {
            // A different ID is required at each step, including after a conflict.
            for (expected, status, replacement) in [
                ("first", "200 OK", "second"),
                ("second", "409 Conflict", "third"),
                ("third", "201 Created", "fourth"),
            ] {
                let (mut stream, _) = listener.accept()?;
                stream.set_read_timeout(Some(Duration::from_secs(4)))?;
                let mut found = false;
                for line in BufReader::new(&stream).lines() {
                    let line = line?;
                    if line.is_empty() {
                        break;
                    }
                    found |= line.eq_ignore_ascii_case(&format!("cookie: JSESSIONID={expected}"));
                }
                let status = if found { status } else { "401 Unauthorized" };
                write!(stream,"HTTP/1.1 {status}\r\nSet-Cookie: JSESSIONID={replacement}; Path=/; HttpOnly\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")?;
            }
            Ok(())
        });
        tauri::async_runtime::block_on(async {
            let client = reqwest::Client::builder()
                .no_proxy()
                .timeout(Duration::from_secs(4))
                .build()?;
            let mut headers = HeaderMap::new();
            headers.insert(
                SET_COOKIE,
                HeaderValue::from_static("JSESSIONID=first; Path=/"),
            );
            let mut cookie = SessionCookie::login(&headers)?;
            for (request, expected) in [
                (client.get(&url), 200),
                (client.post(&url), 409),
                (client.post(&url), 201),
            ] {
                assert_eq!(cookie.send(request).await?.status().as_u16(), expected);
            }
            Ok::<_, Box<dyn std::error::Error>>(())
        })?;
        server.join().map_err(|_| "session fixture failed")??;
        Ok(())
    }
}
