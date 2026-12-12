
:- module(protocol, [
    read_message/2,
    write_message/2,
    decode_message/2,
    encode_message/2
]).

:- use_module(library(http/json)).
:- use_module(library(readutil)).


% --------------------------------------------------
% Декодирование JSON-строки
% --------------------------------------------------

decode_message(JsonLine, Result) :-
    (
        string(JsonLine),
        atom_string(JsonAtom, JsonLine),
        catch(
            atom_json_dict(
                JsonAtom,
                Dict,
                [value_string_as(string)]
            ),
            _,
            fail
        ),
        is_dict(Dict)
    ->
        Result = ok(Dict)
    ;
        Result = error(invalid_json)
    ).


% --------------------------------------------------
% Кодирование Prolog-словаря в JSON
% --------------------------------------------------

encode_message(Dict, Result) :-
    (
        is_dict(Dict),
        catch(
            with_output_to(
                string(JsonLine),
                json_write_dict(current_output, Dict, [width(0)])
            ),
            _,
            fail
        )
    ->
        Result = ok(JsonLine)
    ;
        Result = error(invalid_message)
    ).


% --------------------------------------------------
% Чтение одного NDJSON-сообщения
% --------------------------------------------------

read_message(Stream, Result) :-
    read_line_to_string(Stream, Line),

    (
        Line == end_of_file
    ->
        Result = error(end_of_stream)
    ;
        Line == ""
    ->
        Result = error(empty_message)
    ;
        decode_message(Line, Result)
    ).


% --------------------------------------------------
% Запись одного NDJSON-сообщения
% --------------------------------------------------

write_message(Stream, Dict) :-
    encode_message(Dict, Result),

    (
        Result = ok(JsonLine)
    ->
        format(Stream, '~s~n', [JsonLine]),
        flush_output(Stream)
    ;
        Result = error(Error),
        throw(error(protocol_error(Error), write_message/2))
    ).
