(ns aoc-clj-elf.grid.spec
  "Specs for `aoc-clj-elf.grid` options, and readable error messages."
  (:require [clojure.spec.alpha :as s]
            [clojure.string :as str]))

(def colour-names
  #{:red :green :yellow :blue :magenta :cyan :white :grey :gray :black :orange})

(def ^:private opt-keys
  #{:bounds :cell :char :color :coords :mode :info :delay-ms :layers :border})

(def ^:private layer-keys #{:points :char :color :label})

(s/def ::point (s/tuple int? int?))
(s/def ::rgb (s/and (s/tuple number? number? number?)
                    (fn [v] (every? #(<= 0 (Math/round (double %)) 255) v))))
(s/def ::colour (s/or :named colour-names :rgb ::rgb))


(s/def :opts/bounds fn?)
(s/def :opts/cell fn?)
(s/def :opts/char fn?)
(s/def :opts/color fn?)
(s/def :opts/coords #{:xy :row-col})
(s/def :opts/mode #{:chars :pixels})
(s/def :opts/info any?)
(s/def :opts/delay-ms nat-int?)
(s/def :opts/border boolean?)
(s/def :opts/layers (s/coll-of (s/nilable ::layer) :kind sequential?))

(s/def :layer/char (s/or :char char? :string string? :fn fn?))
(s/def :layer/label string?)

(s/def ::layer (s/keys :opt-un [:layer/char :layer/label]))
(s/def ::opts (s/keys :opt-un [:opts/bounds :opts/cell :opts/char :opts/color
                               :opts/coords :opts/mode :opts/info :opts/delay-ms
                               :opts/layers :opts/border]))

(def ^:private colour-text
  "a colour: one of :red :green :yellow :blue :magenta :cyan :white :grey (or :gray) :black :orange, or [r g b] with numbers 0-255")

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
      :border "true or false"
      :layers "a sequence of layer maps (nil entries are skipped)"
      :points "a point [x y] (two ints)"
      :points-coll "a collection of points [x y] (two ints), a map of [x y] to value, or nil"
      :label "a string"
      "a valid value")))

(defn- show [v]
  (let [s (pr-str v)]
    (if (> (count s) 100) (str (subs s 0 100) "...") s)))

(defn- path-str [in]
  (if (seq in) (str/join " " (map pr-str in)) "opts"))

(defn- unknown-keys [m allowed in]
  (for [k (sort-by pr-str (keys m)) :when (not (contains? allowed k))]
    {:path (conj in k)
     :message (str "unknown key (allowed: " (str/join " " (sort allowed)) ")")}))

(def ^:private max-bad-points 3)

(defn- points-problems [points in]
  (cond
    (nil? points) nil

    (not (coll? points))
    [{:path in :message (str "got " (show points) ", expected a collection of points "
                             "[x y] (two ints), a map of [x y] to value, or nil")}]

    :else
    (let [items (if (map? points) (keys points) points)
          bad (into [] (remove #(s/valid? ::point %)) items)]
      (concat
       (for [p (take max-bad-points bad)]
         {:path in :message (str "got " (show p) ", expected a point [x y] (two ints)")})
       (when (> (count bad) max-bad-points)
         [{:path in :message (str "... and " (- (count bad) max-bad-points) " more bad points")}])))))

(defn- layer-problems [i layer]
  (cond
    (nil? layer) nil

    (not (map? layer))
    [{:path [:layers i] :message (str "got " (show layer) ", expected a layer map")}]

    :else
    (concat
     (when (contains? layer :points)
       (points-problems (:points layer) [:layers i :points]))
     (when (and (contains? layer :color)
                (not (fn? (:color layer)))
                (not (s/valid? ::colour (:color layer))))
       [{:path [:layers i :color]
         :message (str "got " (show (:color layer)) ", expected "
                       (expected [:layers i :color]))}]))))

(defn- problems [opts]
  (if-not (map? opts)
    [{:path [] :message (str "must be a map, got " (pr-str opts))}]
    (let [layers (:layers opts)
          unknown (concat (unknown-keys opts opt-keys [])
                          (when (sequential? layers)
                            (apply concat
                                   (map-indexed
                                    (fn [i l]
                                      (when (map? l)
                                        (unknown-keys l layer-keys [:layers i])))
                                    layers))))
          layer-ps (when (sequential? layers)
                     (apply concat (map-indexed layer-problems layers)))
          explained (->> (:clojure.spec.alpha/problems (s/explain-data ::opts opts))
                         (remove (fn [{:keys [in]}] (some number? in)))
                         (map (fn [{:keys [in val]}]
                                (let [in (vec in)]
                                  {:path in
                                   :message (str "got " (show val)
                                                 ", expected " (expected in))})))
                         distinct)
          layer-spec (->> (:clojure.spec.alpha/problems (s/explain-data ::opts opts))
                          (filter (fn [{:keys [in]}] (and (some number? in)
                                                          (not (number? (last in))))))
                          (map (fn [{:keys [in val]}]
                                 (let [in (vec in)]
                                   {:path in
                                    :message (str "got " (show val) ", expected "
                                                  (expected in))})))
                          distinct)]
      (concat unknown explained layer-spec layer-ps))))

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
