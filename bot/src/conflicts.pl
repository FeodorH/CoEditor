
:- module(conflicts, [
    detect_conflicts/3,
    conflict_pair/2,
    max_conflict_group_size/1
]).

% Максимальное количество операций в одной группе.
max_conflict_group_size(3).


% --------------------------------------------------
% Определение конфликта между двумя операциями
% --------------------------------------------------

conflict_pair(Op1, Op2) :-
    get_dict(position, Op1, Pos1),
    get_dict(delete_length, Op1, Len1),
    get_dict(position, Op2, Pos2),
    get_dict(delete_length, Op2, Len2),

    (
        % Две вставки в одну позицию.
        (Len1 =:= 0, Len2 =:= 0, Pos1 =:= Pos2)

        ;

        % Вставка попадает внутрь удаляемого диапазона.
        (Len1 =:= 0, Len2 > 0,
         Pos1 >= Pos2, Pos1 < Pos2 + Len2)

        ;

        (Len2 =:= 0, Len1 > 0,
         Pos2 >= Pos1, Pos2 < Pos1 + Len1)

        ;

        % Два изменяемых диапазона пересекаются.
        (Len1 > 0, Len2 > 0,
         Pos1 < Pos2 + Len2,
         Pos2 < Pos1 + Len1)
    ),
    !.


% --------------------------------------------------
% Построение связных компонентов графа конфликтов
% --------------------------------------------------

connected_component(Seed, Operations, Component) :-
    expand_component([Seed], Operations, [], Component).

expand_component([], _, Visited, Visited).

expand_component([Current | Queue], Operations, Visited, Component) :-
    get_dict(operation_id, Current, CurrentId),

    (
        member_operation_id(CurrentId, Visited)
    ->
        expand_component(Queue, Operations, Visited, Component)
    ;
        findall(
            Neighbor,
            (
                member(Neighbor, Operations),
                get_dict(operation_id, Neighbor, NeighborId),
                NeighborId \== CurrentId,
                conflict_pair(Current, Neighbor),
                \+ member_operation_id(NeighborId, Visited)
            ),
            Neighbors
        ),

        append(Queue, Neighbors, NewQueue),
        expand_component(
            NewQueue,
            Operations,
            [Current | Visited],
            Component
        )
    ).


member_operation_id(Id, Operations) :-
    member(Op, Operations),
    get_dict(operation_id, Op, ExistingId),
    ExistingId == Id,
    !.

% --------------------------------------------------
% Поиск всех связных компонентов
% --------------------------------------------------

find_components([], []).

find_components([Seed | Rest], [Component | Components]) :-
    connected_component(Seed, [Seed | Rest], Component),

    exclude(
        operation_in_component(Component),
        Rest,
        Remaining
    ),

    find_components(Remaining, Components).

operation_in_component(Component, Operation) :-
    get_dict(operation_id, Operation, Id),
    member_operation_id(Id, Component).


% --------------------------------------------------
% Разделение конфликтных и независимых операций
% --------------------------------------------------

detect_conflicts(Operations, Groups, Independent) :-
    find_components(Operations, Components),
    classify_components(Components, Groups, Independent).

classify_components([], [], []).

classify_components([Component | Rest], Groups, Independent) :-
    length(Component, Size),
    max_conflict_group_size(MaxSize),

    classify_component(
        Size,
        MaxSize,
        Component,
        GroupPart,
        IndependentPart
    ),

    classify_components(Rest, OtherGroups, OtherIndependent),

    append(GroupPart, OtherGroups, Groups),
    append(IndependentPart, OtherIndependent, Independent).

classify_component(1, _, Component, [], Component).

classify_component(Size, MaxSize, Component,
                   [conflict_group(Component)], []) :-
    Size >= 2,
    Size =< MaxSize.

classify_component(Size, MaxSize, Component,
                   [group_too_large(Component)], []) :-
    Size > MaxSize.
