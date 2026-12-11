(ns coeditor.util.json
  (:require [cheshire.core :as json]))

(defn encode
  "Clojure map -> JSON string"
  [data]
  (json/generate-string data))

(defn decode
  "JSON string -> Clojure map с keyword-ключами.
   Возвращает nil, если строка пустая или невалидный JSON."
  [s]
  (when (and s (not (empty? s)))
    (try
      (json/parse-string s true)
      (catch Exception _
        nil))))