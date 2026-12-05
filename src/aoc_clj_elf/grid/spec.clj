(ns aoc-clj-elf.grid.spec
  "Specs for `aoc-clj-elf.grid` options, and readable error messages."
  (:require [clojure.spec.alpha :as s]
            [clojure.string :as str]))

(def colour-names
  #{:red :green :yellow :blue :magenta :cyan :white :grey :black :orange})

(def ^:private opt-keys
  #{:bounds :cell :char :color :coords :mode :info :delay-ms :layers})

(def ^:private layer-keys #{:points :char :color :label})

(s/def ::point (s/tuple int? int?))
(s/def ::rgb (s/and (s/tuple int? int? int?)
                    (fn [v] (every? #(<= 0 % 255) v))))
(s/def ::colour (s/or :named colour-names :rgb ::rgb))

(s/def ::points (s/or :coll (s/coll-of ::point)
                      :map (s/map-of ::point any?)))

(s/def :opts/bounds fn?)
(s/def :opts/cell fn?)
(s/def :opts/char fn?)
(s/def :opts/color fn?)
(s/def :opts/coords #{:xy :row-col})
(s/def :opts/mode #{:chars :pixels})
(s/def :opts/info any?)
(s/def :opts/delay-ms nat-int?)
(s/def :opts/layers (s/coll-of ::layer :kind vector?))

(s/def :layer/points ::points)
(s/def :layer/char (s/or :char char? :string string? :fn fn?))
(s/def :layer/color (s/or :colour ::colour :fn fn?))
(s/def :layer/label string?)

(s/def ::layer (s/keys :opt-un [:layer/points :layer/char :layer/color :layer/label]))
(s/def ::opts (s/keys :opt-un [:opts/bounds :opts/cell :opts/char :opts/color
                               :opts/coords :opts/mode :opts/info :opts/delay-ms
                               :opts/layers]))

(def ^:private colour-text
  "a colour: one of :red :green :yellow :blue :magenta :cyan :white :grey :black :orange, or [r g b] with ints 0-255")

(defn- expected [in]
  (let [layer? (some number? in)
        k (last (filter keyword? in))]
    (case k
      :bounds "a function of the grid returning [min-x min-y max-x max-y]"
      :cell "a function of the grid and a point returning the cell value"
      :char (if layer? "a character, a string, or a function of the value" "a function of the cell value")
      :color (if layer? (str "a colour or a function of the value; " colour-text)
                 "a function of the cell value returning a colour")
      :coords "one of :xy, :row-col"
      :mode "one of :chars, :pixels"
      :delay-ms "a non-negative integer"
      :layers "a vector of layer maps"
      :points "a collection of points [x y] (two ints), or a map of [x y] to value"
      :label "a string"
      "a valid value")))

(defn- path-str [in]
  (if (seq in) (str/join " " (map pr-str in)) "opts"))

(defn- unknown-keys [m allowed in]
  (for [k (keys m) :when (not (contains? allowed k))]
    {:path (conj in k)
     :message (str "unknown key (allowed: " (str/join " " (sort allowed)) ")")}))

(defn- problems [opts]
  (if-not (map? opts)
    [{:path [] :message (str "must be a map, got " (pr-str opts))}]
    (let [layers (:layers opts)
          unknown (concat (unknown-keys opts opt-keys [])
                          (when (vector? layers)
                            (apply concat
                                   (map-indexed
                                    (fn [i l]
                                      (when (map? l)
                                        (unknown-keys l layer-keys [:layers i])))
                                    layers))))
          explained (->> (:clojure.spec.alpha/problems (s/explain-data ::opts opts))
                         (map (fn [{:keys [in val]}]
                                (let [in (vec in)]
                                  {:path in
                                   :message (str "got " (pr-str val)
                                                 ", expected " (expected in))})))
                         distinct)]
      (concat unknown explained))))

(defn- problem-line [{:keys [path message]}]
  (str "  " (path-str path) ": " message))

(defn check-opts!
  "Returns `opts` when valid, otherwise throws ex-info with `:problems`."
  [opts]
  (let [ps (vec (problems opts))]
    (if (empty? ps)
      opts
      (throw (ex-info (str "Invalid grid options:\n"
                           (str/join "\n" (map problem-line ps)))
                      {:type :aoc-clj-elf.grid/invalid-opts
                       :problems ps})))))

(defn constant-form?
  "True for literal forms only: keywords, numbers, strings, chars, booleans,
  nil, and vectors/maps/sets of those. Symbols and lists are not constant."
  [form]
  (cond
    (or (keyword? form) (number? form) (string? form) (char? form)
        (boolean? form) (nil? form)) true
    (map? form) (every? constant-form? (mapcat identity form))
    (or (vector? form) (set? form)) (every? constant-form? form)
    :else false))
