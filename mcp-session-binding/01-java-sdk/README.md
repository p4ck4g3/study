# Lab 01: MCP session binding (Java SDK)

A small MCP server shows what happens when an application authenticates users but does not
bind MCP sessions to them. It is built on the
[MCP Java SDK](https://github.com/modelcontextprotocol/java-sdk) 2.2.0 and uses Streamable
HTTP. Runs in Docker, no API keys.

The SDK is not at fault here. Its documentation says the transport routes requests by session
ID, and that binding a session to a user is the job of the server that authenticates users.
See [Authentication and Session Binding](https://java.sdk.modelcontextprotocol.io/latest/server/#authentication-and-session-binding).
The MCP [Security Best Practices](https://modelcontextprotocol.io/docs/2025-11-25/tutorials/security/security_best_practices#session-hijacking)
say the same: servers SHOULD bind session IDs to user-specific information.

This lab shows that step from the application's side. First it shows what an attacker can do
when the application skips it, then shows a filter that closes the gap.

## Test users

| Role | Who | Color in the terminal |
|------|-----|-----------------------|
| Victim | Papa-Figo, with his own token | magenta |
| Attacker | Chico do Pentest, with his own valid token | cyan |
| Leak | an action on Papa-Figo's session that worked for Chico | white on red |

All data is fictitious.

## What you will see

Papa-Figo opens an MCP session and stores a private note with the `add_note` tool. Chico
logs in with his own valid token and sends requests that carry Papa-Figo's `Mcp-Session-Id`.

The lab assumes Chico already has the session ID. Session IDs are random UUIDs, so this lab
does not show how one is obtained. The SDK docs list realistic ways one leaks: logs, proxies,
and clients that share one session between users.

| Step | Request from Chico | Without binding | With binding |
|------|--------------------|-----------------|--------------|
| A1 | `tools/call read_notes` | Papa-Figo's note | 404 |
| A2 | `tools/call add_note` | the note lands in Papa-Figo's session | 404 |
| A3 | `GET /mcp` | the session's notification stream opens | 404 |
| A4 | `DELETE /mcp` | Papa-Figo's session ends | 404 |

Three controls run first. They check that authentication is enforced, that Papa-Figo can
read his own note, and that Chico's own session is empty.

```
[chico   ] now using his own token with Papa-Figo's session id 7d5b22c1...
[leak    ] A1 read_notes -> HTTP 200 notes=[Papa-Figo: card ending 4421, appointment on Nov 15]
[leak    ] A2 add_note -> HTTP 200; Papa-Figo now reads notes=[..., written by Chico]
[leak    ] A3 GET notification stream -> HTTP 200 text/event-stream;charset=UTF-8
[leak    ] A4 DELETE -> HTTP 200; Papa-Figo's next call -> HTTP 404
```

## Run

```bash
./reproduce.sh
```

The script builds the image, which downloads the Maven dependencies once. It then runs the
server twice, each time with `--network none`. The first run uses `SESSION_BINDING=off`, the
second `SESSION_BINDING=on`.

It exits with status 0 when the attacks work without binding and are all refused with it.
See `EXPECTED_OUTPUT.txt` for a sample run; session IDs change on every run.
Colors only appear on a terminal (`NO_COLOR=1` disables, `FORCE_COLOR=1` forces).

## How it works

- **`src/main/java/lab/NotesServer.java`:** an embedded Tomcat with the SDK's
  `HttpServletStreamableServerTransportProvider` and two tools that keep notes per session.
  - `BearerFilter` authenticates each request.
  - `SessionBindingFilter` (on with `SESSION_BINDING=on`) is the binding the SDK docs describe:
    - it runs after authentication;
    - it records the user when the transport sets `Mcp-Session-Id` on the `initialize` response;
    - it answers `404`, the same status as an unknown session, when another user presents that
      ID.
- **`attack.py`:** the controls and the four requests, Python standard library only.
- **`Dockerfile`, `reproduce.sh`:** the image, the two runs and the expected exit codes.

## Why it works without binding

Authentication answers *who is calling*. The session ID answers *which conversation this
request belongs to*. The transport looks up the session by its ID alone, because it has no
notion of a user. That is by design, and the docs say so.

If the application never ties the two together, any authenticated user who holds a session ID
can act inside that session.

## Notes for your own server

- **Spring:** [MCP Security](https://github.com/spring-ai-community/mcp-security) offers
  opt-in session binding for the Spring AI transports.
- **SSE transport:** the deprecated SSE transport sends the session ID in the body of the SSE
  stream, not in a header, so a filter like this one cannot capture it. The SDK docs recommend
  Streamable HTTP on servers that authenticate users.
- **Shared clients:** once sessions are bound, a client that shares one MCP session between
  several users gets refused for all but the first. Such a client needs one session per user.
