
:- module(merge, [
    merge_document/3
]).

:- use_module(operations).
:- use_module(conflicts).
:- use_module(library(pairs)).


% --------------------------------------------------
% Основная функция объединения
% --------------------------------------------------

merge_document(Text, Operations, Result) :-
    (
        string(Text),
        validate_batch(Operations, Validation),
        Validation == ok
    ->
        string_length(Text, TextLength),

        (
            find_out_of_bounds(Operations, TextLength, InvalidOperation)
        ->
            out_of_bounds_error(
                InvalidOperation,
                TextLength,
                Result
            )
        ;
            detect_conflicts(Operations, Groups, Independent),

            (
                member(group_too_large(BigGroup), Groups)
            ->
                too_large_error(BigGroup, Result)
            ;
                build_patches(
                    Text,
                    Groups,
                    Independent,
                    Patches,
                    Conflicts
                ),

                sort_patches(Patches, SortedPatches),

                apply_patches(Text, SortedPatches, MergeResult),

                (
                    string(MergeResult)
                ->
                    build_success_result(
                        MergeResult,
                        Operations,
                        Independent,
                        Conflicts,
                        Result
                    )
                ;
                    Result = error(_{
                        code: "merge_failed",
                        details: _{}
                    })
                )
            )
        )
    ;
        Result = error(_{
            code: "invalid_input",
            details: _{}
        })
    ).


% --------------------------------------------------
% Проверка границ операций
% --------------------------------------------------

find_out_of_bounds(Operations, TextLength, InvalidOperation) :-
    member(InvalidOperation, Operations),
    get_dict(position, InvalidOperation, Position),
    get_dict(delete_length, InvalidOperation, DeleteLength),

    EndPosition is Position + DeleteLength,

    (
        Position > TextLength
        ;
        EndPosition > TextLength
    ),
    !.


out_of_bounds_error(Operation, TextLength, error(_{
    code: "position_out_of_range",
    details: _{
        operation_id: OperationId,
        position: Position,
        delete_length: DeleteLength,
        document_length: TextLength
    }
})) :-
    get_dict(operation_id, Operation, OperationId),
    get_dict(position, Operation, Position),
    get_dict(delete_length, Operation, DeleteLength).


% --------------------------------------------------
% Ошибка слишком большой конфликтной группы
% --------------------------------------------------

too_large_error(Operations, error(_{
    code: "group_too_large",
    details: _{
        max_group_size: MaxSize,
        actual_group_size: ActualSize,
        operation_ids: OperationIds
    }
})) :-
    max_conflict_group_size(MaxSize),
    length(Operations, ActualSize),
    operation_ids(Operations, OperationIds).


% --------------------------------------------------
% Формирование успешного результата
% --------------------------------------------------

build_success_result(
    MergedText,
    Operations,
    Independent,
    Conflicts,
    ok(_{
        merged_text: MergedText,
        processed_operation_ids: ProcessedIds,
        independent_operation_ids: IndependentIds,
        conflicted_operation_ids: ConflictedIds,
        conflicts: Conflicts
    })
) :-
    operation_ids(Operations, ProcessedIds),
    operation_ids(Independent, IndependentIds),
    conflict_operation_ids(Conflicts, ConflictedIds).


operation_ids(Operations, Ids) :-
    findall(
        Id,
        (
            member(Operation, Operations),
            get_dict(operation_id, Operation, Id)
        ),
        UnsortedIds
    ),
    sort(UnsortedIds, Ids).

conflict_operation_ids(Conflicts, Ids) :-
    findall(
        Id,
        (
            member(Conflict, Conflicts),
            get_dict(operation_ids, Conflict, ConflictIds),
            member(Id, ConflictIds)
        ),
        Ids
    ).


% --------------------------------------------------
% Формирование патчей
% --------------------------------------------------

build_patches(Text, Groups, Independent, Patches, Conflicts) :-
    maplist(
        independent_patch,
        Independent,
        IndependentPatches
    ),

    build_conflicts(
        Text,
        Groups,
        1,
        ConflictPatches,
        Conflicts
    ),

    append(
        IndependentPatches,
        ConflictPatches,
        Patches
    ).


independent_patch(
    Operation,
    patch(Position, DeleteLength, InsertText)
) :-
    get_dict(position, Operation, Position),
    get_dict(delete_length, Operation, DeleteLength),
    get_dict(insert_text, Operation, InsertText).


% --------------------------------------------------
% Построение конфликтных групп
% --------------------------------------------------

build_conflicts(_, [], _, [], []).

build_conflicts(
    Text,
    [conflict_group(Operations) | Rest],
    GroupId,
    [Patch | Patches],
    [Conflict | Conflicts]
) :-
    build_conflict(
        Text,
        Operations,
        GroupId,
        Patch,
        Conflict
    ),

    NextGroupId is GroupId + 1,

    build_conflicts(
        Text,
        Rest,
        NextGroupId,
        Patches,
        Conflicts
    ).


build_conflict(
    Text,
    Operations,
    GroupId,
    patch(Start, SpanLength, Block),
    Conflict
) :-
    findall(
        Position,
        (
            member(Op, Operations),
            get_dict(position, Op, Position)
        ),
        Positions
    ),

    min_list(Positions, Start),

    findall(
        End,
        (
            member(Op, Operations),
            get_dict(position, Op, Position),
            get_dict(delete_length, Op, DeleteLength),
            End is Position + DeleteLength
        ),
        Ends
    ),

    max_list(Ends, Finish),

    SpanLength is Finish - Start,

    sub_string(
        Text,
        Start,
        SpanLength,
        _,
        Segment
    ),

    maplist(
        build_variant(Segment, Start),
        Operations,
        Variants
    ),

    sort_variants(Variants, SortedVariants),

    render_variants(SortedVariants, Block),

    operation_ids(Operations, OperationIds),

    variants_to_dicts(
        SortedVariants,
        VariantDicts
    ),

    Conflict = _{
        group_id: GroupId,
        position: Start,
        original_text: Segment,
        operation_ids: OperationIds,
        variants: VariantDicts
    }.


% --------------------------------------------------
% Построение вариантов
% --------------------------------------------------

build_variant(
    Segment,
    Start,
    Operation,
    variant(Id, VariantText)
) :-
    get_dict(operation_id, Operation, Id),
    get_dict(position, Operation, Position),

    RelativePosition is Position - Start,

    put_dict(
        position,
        Operation,
        RelativePosition,
        RelativeOperation
    ),

    apply_operation(
        Segment,
        RelativeOperation,
        VariantText
    ).


variants_to_dicts(Variants, Dicts) :-
    maplist(variant_to_dict, Variants, Dicts).


variant_to_dict(
    variant(Id, Text),
    _{
        operation_id: Id,
        text: Text
    }
).


% --------------------------------------------------
% Сортировка вариантов
% --------------------------------------------------

sort_variants(Variants, SortedVariants) :-
    map_list_to_pairs(
        variant_sort_key,
        Variants,
        Pairs
    ),

    keysort(Pairs, SortedPairs),
    pairs_values(SortedPairs, SortedVariants).


variant_sort_key(variant(Id, _), Id).


% --------------------------------------------------
% Формирование текстовых маркеров
% --------------------------------------------------

render_variants(
    [variant(Id, Text) | Rest],
    Block
) :-
    format(
        string(Header),
        "<<<<<<< CONFLICT~n[operation: ~s]~n~s~n",
        [Id, Text]
    ),

    render_variant_tail(Rest, Tail),

    string_concat(Header, Tail, Block).


render_variant_tail(
    [variant(Id, Text)],
    Block
) :-
    format(
        string(Block),
        "=======~n[operation: ~s]~n~s~n>>>>>>> END CONFLICT~n",
        [Id, Text]
    ).


render_variant_tail(
    [variant(Id, Text) | Rest],
    Block
) :-
    format(
        string(Header),
        "=======~n[operation: ~s]~n~s~n",
        [Id, Text]
    ),

    render_variant_tail(Rest, Tail),

    string_concat(Header, Tail, Block).


% --------------------------------------------------
% Сортировка патчей: от конца документа к началу
% --------------------------------------------------

sort_patches(Patches, SortedPatches) :-
    map_list_to_pairs(
        patch_sort_key,
        Patches,
        Pairs
    ),

    keysort(Pairs, SortedPairs),
    pairs_values(SortedPairs, SortedPatches).


patch_sort_key(
    patch(Position, DeleteLength, _),
    key(NegPosition, NegDeleteLength)
) :-
    NegPosition is -Position,
    NegDeleteLength is -DeleteLength.


% --------------------------------------------------
% Применение патчей
% --------------------------------------------------

apply_patches(Text, [], Text).

apply_patches(
    Text,
    [patch(Position, DeleteLength, InsertText) | Rest],
    Result
) :-
    string_length(Text, TextLength),

    EndPosition is Position + DeleteLength,

    (
        Position >= 0,
        EndPosition =< TextLength
    ->
        sub_string(
            Text,
            0,
            Position,
            _,
            Prefix
        ),

        SuffixLength is TextLength - EndPosition,

        sub_string(
            Text,
            EndPosition,
            SuffixLength,
            0,
            Suffix
        ),

        string_concat(Prefix, InsertText, Partial),
        string_concat(Partial, Suffix, UpdatedText),

        apply_patches(UpdatedText, Rest, Result)
    ;
        Result = error(position_out_of_range)
    ).
