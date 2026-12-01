
:- module(operations, [
    validate_operation/2,
    validate_batch/2,
    apply_operation/3
]).

% Проверка одной операции
validate_operation(Op, Result) :-
    (   valid_operation(Op)
    ->  Result = ok
    ;   Result = error(invalid_operation)
    ).

valid_operation(Op) :-
    is_dict(Op),

    get_dict(operation_id, Op, OperationId),
    non_empty_string(OperationId),

    get_dict(document_id, Op, DocumentId),
    valid_identifier(DocumentId),

    get_dict(user_id, Op, UserId),
    valid_identifier(UserId),

    get_dict(base_version, Op, BaseVersion),
    non_negative_integer(BaseVersion),

    get_dict(type, Op, Type),
    memberchk(Type, ["insert", "delete", "replace"]),

    get_dict(position, Op, Position),
    non_negative_integer(Position),

    get_dict(delete_length, Op, DeleteLength),
    non_negative_integer(DeleteLength),

    get_dict(insert_text, Op, InsertText),
    string(InsertText),

    valid_operation_type(Type, DeleteLength, InsertText).


% Проверка идентификаторов
valid_identifier(Value) :-
    integer(Value), !.

valid_identifier(Value) :-
    non_empty_string(Value).

non_empty_string(Value) :-
    string(Value),
    string_length(Value, Length),
    Length > 0.

non_negative_integer(Value) :-
    integer(Value),
    Value >= 0.


% Проверка параметров конкретного типа операции
valid_operation_type("insert", 0, InsertText) :-
    string_length(InsertText, Length),
    Length > 0.

valid_operation_type("delete", DeleteLength, InsertText) :-
    DeleteLength > 0,
    InsertText == "".

valid_operation_type("replace", DeleteLength, _) :-
    DeleteLength > 0.


% Проверка целого пакета операций
validate_batch(Operations, Result) :-
    (   is_list(Operations),
        Operations \= []
    ->  validate_batch_content(Operations, Result)
    ;   Result = error(empty_batch)
    ).

validate_batch_content(Operations, Result) :-
    (   validate_all_operations(Operations)
    ->  validate_batch_consistency(Operations, Result)
    ;   Result = error(invalid_operation_in_batch)
    ).

validate_all_operations([]).

validate_all_operations([Operation | Rest]) :-
    validate_operation(Operation, ok),
    validate_all_operations(Rest).


% Все операции должны относиться к одному документу
% и одной исходной версии
validate_batch_consistency([First | Rest], Result) :-
    get_dict(document_id, First, DocumentId),
    get_dict(base_version, First, BaseVersion),

    (   forall(
            member(Op, Rest),
            (
                get_dict(document_id, Op, DocumentId),
                get_dict(base_version, Op, BaseVersion)
            )
        )
    ->  validate_unique_ids([First | Rest], Result)
    ;   Result = error(mixed_document_or_version)
    ).


% Идентификаторы операций должны быть уникальными
validate_unique_ids(Operations, Result) :-
    findall(
        Id,
        (
            member(Op, Operations),
            get_dict(operation_id, Op, Id)
        ),
        Ids
    ),

    sort(Ids, UniqueIds),

    length(Ids, OriginalLength),
    length(UniqueIds, UniqueLength),

    (   OriginalLength =:= UniqueLength
    ->  Result = ok
    ;   Result = error(duplicate_operation_id)
    ).


% Применение одной операции к исходному тексту
apply_operation(Text, Operation, Result) :-
    (   string(Text),
        validate_operation(Operation, ok)
    ->  apply_valid_operation(Text, Operation, Result)
    ;   Result = error(invalid_input)
    ).

apply_valid_operation(Text, Operation, Result) :-
    get_dict(position, Operation, Position),
    get_dict(delete_length, Operation, DeleteLength),
    get_dict(insert_text, Operation, InsertText),

    string_length(Text, TextLength),

    EndPosition is Position + DeleteLength,

    (   Position =< TextLength,
        EndPosition =< TextLength
    ->  sub_string(Text, 0, Position, _, Prefix),

        SuffixLength is TextLength - EndPosition,

        sub_string(
            Text,
            EndPosition,
            SuffixLength,
            0,
            Suffix
        ),

        string_concat(Prefix, InsertText, Partial),
        string_concat(Partial, Suffix, Result)
    ;   Result = error(position_out_of_range)
    ).
