# Lab 01: a WebSocket size limit that does not stop the message (hypercorn)

[hypercorn](https://github.com/pgjones/hypercorn) is an ASGI server for Python. It has a limit for the size of a
WebSocket message, `websocket_max_message_size`, 16 MiB by default. In release 0.18.0 a message that goes over the limit
gets the answer "too big", but the server keeps storing it. One client that sends about 1 MiB makes the server hold
about 1 GiB. Release 0.19.0 fixes this. The lab runs both. Runs in Docker, no API keys.

| | |
|---|---|
| Project | [pgjones/hypercorn](https://github.com/pgjones/hypercorn), [PyPI](https://pypi.org/project/hypercorn/) |
| Affected | 0.18.0 (tested here) |
| Fixed | [0.19.0](https://pypi.org/project/hypercorn/0.19.0/), commit [bea8c17](https://github.com/pgjones/hypercorn/commit/bea8c17e741bbe05d96b5a2ab49a6994f46368e9) |
| Class | denial of service (memory), CWE-770 and CWE-409 |
| Code | [`protocol/ws_stream.py`](https://github.com/pgjones/hypercorn/blob/0.18.0/src/hypercorn/protocol/ws_stream.py) |
| Found by | [p4ck4g3](https://github.com/p4ck4g3) |

## Not a security issue for the project

I reported this privately on 2026-12-13. The maintainer fixed it, released 0.19.0 on 2026-12-29 and closed the report as
a bug, not as a security issue. The project's [security policy](https://github.com/pgjones/hypercorn/security/policy),
added on the same day, does not count denial of service as a security issue, so there is no advisory from the project.

I see it differently. The [documentation of 0.18.0](https://github.com/pgjones/hypercorn/blob/0.18.0/docs/discussion/dos_mitigations.rst)
lists this limit as the protection against large WebSocket messages, and it did not protect. Whichever name you prefer,
the advice is the same: update to 0.19.0.

## What you will see

| Step | What the client does | 0.18.0 | 0.19.0 |
|------|---------------------|--------|--------|
| C1 | a message of 5 bytes | answered | answered |
| C2 | a compressed message of 15 MiB, under the limit | answered | answered |
| A1 | one message that never ends, 1 MiB sent, 1024 MiB inflated | memory +1097 MiB, connection stays open | memory +80 MiB, connection closed |

C1 and C2 are controls: normal messages have to work in both releases. The 80 MiB on 0.19.0 come mostly from one
read of 64 KiB, which inflates to about 64 MiB before the server can check the size.

```
[leak   ] A1 sent 1.0 MiB -> close code 1009, connection still OPEN, server memory 77 -> 1174 MiB (+1097)
[ok     ] A1 sent 1.0 MiB -> close code 1009, connection closed, server memory 122 -> 203 MiB (+80)
```

## Run

```bash
./reproduce.sh
```

The script builds one image for each release, which downloads the packages once. It then runs each of them with
`--network none` and 3 GB of memory. It exits with status 0 when the memory grows on 0.18.0 and does not on 0.19.0.
See `EXPECTED_OUTPUT.txt` for a full run; the memory numbers change a little every time.
Colors only appear on a terminal (`NO_COLOR=1` disables, `FORCE_COLOR=1` forces).

Use it only on your own machine, or on servers whose owner gave you permission.

## Why the limit does not work in 0.18.0

1. `WebsocketBuffer.extend` writes the new piece into the buffer first and compares the length with the limit afterwards.
2. When the message is too big, `WSStream._handle_events` sends a close frame with code 1009 and leaves the loop. It does
   not clear the buffer and does not close the connection.
3. The next piece of the same message arrives, and step 1 happens again. Nothing ends it.

Compression makes it cheap. The server always offers `permessage-deflate`, and zeros compress about 1000 to 1.
Without compression the limit fails in the same way, but the client has to send every byte itself.

## The fix

On a message that is too big, 0.19.0 clears the buffer and closes the stream:

```diff
 except FrameTooLargeError:
+    self.buffer.clear()
     await self._send_wsproto_event(
         CloseConnection(code=CloseReason.MESSAGE_TOO_BIG)
     )
+    await self.send(StreamClosed(stream_id=self.stream_id))
     break
```

0.19.0 also has a setting to turn compression off, `websocket_enable_per_message_deflate`. It needs Python 3.13 or newer.

## Files

- **`app.py`:** a minimal ASGI application that answers each message with its size.
- **`attack.py`:** the two controls and the attack, Python standard library only.
- **`Dockerfile`, `deps.txt`, `hypercorn-*.txt`:** the image and the packages, pinned by hash.
- **`reproduce.sh`:** the two runs and the expected exit codes.
