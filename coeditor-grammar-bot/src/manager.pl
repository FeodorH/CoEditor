:- module(manager, [ensure_worker/2, worker/2, remove_missing_workers/1,
                   stop_worker/1, stop_all_workers/0]).
:- use_module(library(thread)).
:- dynamic worker_entry/2.

worker(Id, Thread) :-
    with_mutex(worker_registry, worker_entry(Id, Thread)).

ensure_worker(Id, Goal) :-
    with_mutex(worker_registry,
      ( worker_entry(Id, Existing),
        thread_property(Existing, status(Status)),
        memberchk(Status, [running, waiting])
      -> true
      ; retractall(worker_entry(Id, _)),
        thread_create(worker_guard(Id, Goal), Thread, [detached(true)]),
        assertz(worker_entry(Id, Thread))
      )).

worker_guard(Id, Goal) :-
    catch(call(Goal), E, print_message(warning, E)),
    with_mutex(worker_registry, retractall(worker_entry(Id, _))).

stop_worker(Id) :-
    with_mutex(worker_registry,
      ( retract(worker_entry(Id, Thread)) ->
          catch(thread_signal(Thread, throw(document_removed)), _, true)
      ; true
      )).

stop_all_workers :-
    findall(Id, worker_entry(Id, _), Ids),
    maplist(stop_worker, Ids).

remove_missing_workers(Ids) :-
    findall(Id, (worker_entry(Id, _), \+ memberchk(Id, Ids)), Missing),
    maplist(stop_worker, Missing).
