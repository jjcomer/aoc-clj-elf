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

(def ^:private border-fg [110 110 110])

(defn- rgb-vector
  "`c` as [r g b] ints when it is three numbers that round into 0-255, else nil"
  [c]
  (when (and (vector? c) (= 3 (count c)) (every? number? c))
    (let [v (mapv #(Math/round (double %)) c)]
      (when (every? #(<= 0 % 255) v) v))))

(defn rgb
  "[r g b] for a named colour or an [r g b] vector of numbers (rounded to
  ints). Throws for anything else."
  [colour]
  (or (get colours colour)
      (rgb-vector colour)
      (throw (ex-info (str "Unknown colour " (pr-str colour) ": expected one of "
                           ":red :green :yellow :blue :magenta :cyan :white "
                           ":grey (or :gray) :black :orange, or [r g b] with numbers 0-255")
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

(defn- bordered? [{:keys [grid-bounds]} opts]
  (boolean (and (:border opts) grid-bounds)))

(defn- axis
  "Display positions from `lo` to `hi`: the coordinates, plus ::start just
  before `glo` and ::end just after `ghi` when `border?`"
  [lo hi glo ghi border?]
  (if border?
    (mapcat (fn [i] (cond-> []
                      (= i glo) (conj ::start)
                      :always (conj i)
                      (= i ghi) (conj ::end)))
            (range lo (inc hi)))
    (range lo (inc hi))))

(defn layout
  "{:cols :rows}: the display positions across and down a prepared frame.
  Each is a coordinate, or ::start/::end for the border's sides (with
  `:border` in `opts` and a grid with bounds). Lazy; nil without bounds."
  [{:keys [bounds grid-bounds] :as prepared} opts]
  (when-let [[x0 y0 x1 y1] bounds]
    (let [b? (bordered? prepared opts)
          [gx0 gy0 gx1 gy1] grid-bounds]
      {:cols (axis x0 x1 gx0 gx1 b?)
       :rows (axis y0 y1 gy0 gy1 b?)})))

(defn size
  "[width height] of a prepared frame in cells, border included; nil
  without bounds"
  [{:keys [bounds] :as prepared} opts]
  (when-let [[x0 y0 x1 y1] bounds]
    (let [extra (if (bordered? prepared opts) 2 0)]
      [(+ extra (inc (- x1 x0))) (+ extra (inc (- y1 y0)))])))

(def ^:private corners
  {[::start ::start] \┌ [::end ::start] \┐
   [::start ::end] \└ [::end ::end] \┘})

(defn at
  "What is drawn at display position `col`, `row` (from `layout`): the point
  [x y], a border character, or nil for a border gap beside the grid"
  [{[gx0 gy0 gx1 gy1] :grid-bounds} col row]
  (let [c? (number? col)
        r? (number? row)]
    (cond
      (and c? r?) [col row]
      r? (when (<= gy0 row gy1) \│)
      c? (when (<= gx0 col gx1) \─)
      :else (corners [col row]))))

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

(defn- piece-str [prepared ansi? col row]
  (let [p (at prepared col row)]
    (cond
      (vector? p) (cell-str prepared ansi? p)
      (nil? p) (if ansi? (str (bg) " " reset) " ")
      ansi? (str (fg border-fg) p reset)
      :else (str p))))

(defn text
  "Renders a prepared frame to {:text s :clipped? bool}. With `:border` in
  `opts`, the grid is boxed."
  [{:keys [bounds] :as prepared} opts {:keys [max-width max-height ansi?]}]
  (if-not bounds
    {:text "" :clipped? false}
    (let [[w h] (size prepared opts)
          {:keys [cols rows]} (layout prepared opts)
          cw (min w max-width)
          ch (min h max-height)
          cols (vec (take cw cols))
          line (fn [row]
                 (apply str (map #(piece-str prepared ansi? % row) cols)))]
      {:text (str/join "\n" (map line (take ch rows)))
       :clipped? (or (< cw w) (< ch h))})))

