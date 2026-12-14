:- module(agent_protocol, [handle_message/2, make_resolve_request/5]).

:- use_module(library(http/json)).
:- use_module(strategy).

handle_message(Message, Action) :-
    (   is_dict(Message),
        get_dict(type, Message, "bot.conflict_assigned"),
        get_dict(payload, Message, Payload),
        get_dict(document_id, Payload, DocumentId),
        get_dict(conflict_id, Payload, ConflictId),
        get_dict(conflict, Payload, Conflict)
    ->  resolve_conflict(Conflict, Resolution),
        Action = resolve(DocumentId, ConflictId, Resolution)
    ;   Action = ignore
    ).

make_resolve_request(RequestId, DocumentId, ConflictId, Resolution, Request) :-
    Request = _{
        type: "conflict.resolve",
        request_id: RequestId,
        payload: _{
            document_id: DocumentId,
            conflict_id: ConflictId,
            resolution_text: Resolution
        }
    }.
