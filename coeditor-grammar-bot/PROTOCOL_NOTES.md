# CoEditor WebSocket protocol notes

These notes were checked against the supplied `client/CLIENT_SERVER_PROTOCOL.md` and the server implementation in `src/coeditor/ws/server.clj`, `ws/router.clj`, `ws/registry.clj`, `ws/events.clj`, and `realtime/state.clj`.

## Message envelope

Client request:

```json
{
  "type": "session.join",
  "request_id": "unique-request-id",
  "payload": {"nickname": "GrammarBot-15"}
}
```

Successful response:

```json
{
  "type": "response",
  "request_id": "unique-request-id",
  "status": "ok",
  "payload": {}
}
```

Error response uses `status: "error"` and an `error` object containing `code` and `message`.

On opening the WebSocket, the server first sends `connection.established` with `payload.connection_id`. The supplied server code does not provide `user_id` in this event.

## Connection sequence

1. Open a WebSocket.
2. Consume `connection.established`.
3. Send `session.join` with a unique nickname.
4. Send `document.list` on the discovery connection, or `document.open` on a document connection.
5. The successful `document.open` payload contains `document`, `revision`, and `participants`.

The server registry associates at most one open document with a connection. A new `document.open` closes the previous document association on that connection. Nicknames are unique among active connections and are limited to 32 characters.

## Edit request

`document.edit` payload:

```json
{
  "document_id": 15,
  "op_id": "unique-operation-id",
  "base_revision": 41,
  "position": 5,
  "delete_length": 0,
  "insert_text": "new text"
}
```

The success payload contains the resulting `revision` and `op_id`.

The server broadcasts `document.operation` to document subscribers, including the author. Its payload contains `document_id`, `op_id`, `nickname`, `revision`, `position`, `delete_length`, and `insert_text`. The server canonicalizes the position and deletion length against the current revision before broadcasting.

`document.version` in the open response is the persisted database version. `revision` is the in-memory operation revision and is the value used as `base_revision` for edits.

## Coordinates

Offsets and deletion lengths are UTF-16 code units. This matches JavaScript/CodeMirror and JVM string indexing. Prolog code-point offsets therefore must be converted before sending edits and converted from incoming events before changing the local string.

## Event handling

`connection.established`, presence events, and `document.operation` are not command responses. Responses must be correlated by `request_id`. Presence events do not change document text and must not reset debounce.
