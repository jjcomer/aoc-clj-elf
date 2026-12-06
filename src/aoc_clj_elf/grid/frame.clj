(ns aoc-clj-elf.grid.frame
  "Turns a grid plus options into a frame (`prepare`) and a frame into text
  (`text`). Everything here uses internal [x y] points."
  (:require [clojure.string :as str]
            [aoc-clj-elf.grid.shape :as shape]))

(def max-margin
  "How far layer points may stick out past the grid on each side"
  10)

(def max-span
  "Most cells per axis drawn when the grid itself has no bounds"
  2000)

(def ^:private colours
  {:red [230 70 70]
   :green [80 200 90]
   :yellow [235 210 70]
   :blue [90 140 240]
   :magenta [210 100 210]
   :cyan [80 210 220]
   :white [240 240 240]
   :grey [140 140 140]
   :gray [140 140 140]
   :black [10 10 10]
   :orange [245 150 50]})

(def ^:private outside-bg [40 40 40])

(defn- rgb-vector? [c]
  (and (vector? c) (= 3 (count c)) (every? #(and (int? %) (<= 0 % 255)) c)))

(defn rgb
  "[r g b] for a named colour or an [r g b] vector. Throws for anything else."
  [colour]
  (or (get colours colour)
      (when (rgb-vector? colour) colour)
      (throw (ex-info (str "Unknown colour " (pr-str colour) ": expected one of "
                           ":red :green :yellow :blue :magenta :cyan :white "
                           ":grey (or :gray) :black :orange, or [r g b] with ints 0-255")
                      {:type :aoc-clj-elf.grid/unknown-colour :colour colour}))))

(defn default-char
  "The character a cell value is drawn with by default"
  [v]
  (cond
    (char? v) v
    (nil? v) \space
    (true? v) \#
    (false? v) \.
    (and (integer? v) (<= 0 v 9)) (char (+ 48 v))
    :else (let [s (str v)] (if (empty? s) \space (first s)))))

(defn- ->char
  "A `:char` fn's result as one character"
  [c]
  (if (char? c) c (default-char c)))

(defn- layer-entries
  "Seq of [point value] for a layer's :points, in internal form"
  [{:keys [points]} flip?]
  (let [f (if flip? shape/flip identity)]
    (if (map? points)
      (map (fn [[p v]] [(f p) v]) points)
      (map (fn [p] [(f p) ::collection]) points))))

(defn- layer-style [{layer-char :char layer-color :color} v]
  (let [coll? (= ::collection v)
        v (if coll? true v)
        ch (cond
             (nil? layer-char) (if coll? \* (default-char v))
             (fn? layer-char) (->char (layer-char v))
             :else (->char layer-char))
        col (if (fn? layer-color) (layer-color v) layer-color)]
    {:char ch :color col}))

(defn- extent [[x0 y0 x1 y1] points]
  (reduce (fn [[a b c d] [x y]] [(min a x) (min b y) (max c x) (max d y)])
          [x0 y0 x1 y1] points))

(defn- inside? [[x0 y0 x1 y1] [x y]]
  (and (<= x0 x x1) (<= y0 y y1)))

(defn prepare
  "Reads `grid` with `opts` into {:bounds :grid-bounds :cell :value :overlay :dropped}"
  [grid opts]
  (let [{:keys [bounds cell]} (shape/accessors grid opts)
        flip? (= :row-col (:coords opts))
        entries (vec (map-indexed (fn [i l] [i l (layer-entries l flip?)])
                                  (remove nil? (:layers opts))))
        limit-box (if bounds
                    (let [[x0 y0 x1 y1] bounds]
                      [(- x0 max-margin) (- y0 max-margin)
                       (+ x1 max-margin) (+ y1 max-margin)])
                    (let [ps (for [[_ _ es] entries [p _] es] p)]
                      (when (seq ps)
                        (let [mx (apply min (map first ps))
                              my (apply min (map second ps))]
                          [mx my (+ mx (dec max-span)) (+ my (dec max-span))]))))
        keep? (if limit-box #(inside? limit-box %) (constantly true))
        kept (for [[i l es] entries [p v] es :when (keep? p)]
               [p (assoc (layer-style l v) :layer i)])
        dropped (- (reduce + (map (fn [[_ _ es]] (count es)) entries))
                   (count kept))
        overlay (into {} kept)
        pts (keys overlay)
        all-bounds (cond
                     bounds (extent bounds pts)
                     (seq pts) (let [[x y] (first pts)] (extent [x y x y] pts)))
        char-fn (or (:char opts) default-char)
        value (fn [p]
                (let [v (cell p)]
                  {:char (->char (char-fn v))
                   :color (some-> (:color opts) (apply [v]))}))]
    {:bounds all-bounds
     :grid-bounds bounds
     :cell cell
     :value value
     :overlay overlay
     :dropped dropped}))

(defn- fg [colour]
  (let [[r g b] (rgb colour)] (str "\u001b[38;2;" r ";" g ";" b "m")))

(defn- bg []
  (let [[r g b] outside-bg] (str "\u001b[48;2;" r ";" g ";" b "m")))

(def ^:private reset "\u001b[0m")

(defn- cell-str [{:keys [grid-bounds value overlay]} ansi? p]
  (let [o (get overlay p)
        in? (and grid-bounds (inside? grid-bounds p))
        {ch :char color :color} (or o (when in? (value p)))
        ch (or ch \space)
        colour (when color (fg color))]
    (cond
      ansi? (str (when-not in? (bg)) colour ch
                 (when (or colour (not in?)) reset))
      (and (not in?) (nil? o)) "░"
      :else (str ch))))

(defn text
  "Renders a prepared frame to {:text s :clipped? bool}"
  [{:keys [bounds] :as prepared} _opts {:keys [max-width max-height ansi?]}]
  (if-not bounds
    {:text "" :clipped? false}
    (let [[x0 y0 x1 y1] bounds
          w (inc (- x1 x0))
          h (inc (- y1 y0))
          cw (min w max-width)
          ch (min h max-height)
          line (fn [y]
                 (apply str (map #(cell-str prepared ansi? [% y])
                                 (range x0 (+ x0 cw)))))]
      {:text (str/join "\n" (map line (range y0 (+ y0 ch))))
       :clipped? (or (< cw w) (< ch h))})))
