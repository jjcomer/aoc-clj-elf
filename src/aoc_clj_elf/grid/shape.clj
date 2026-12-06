(ns aoc-clj-elf.grid.shape
  "Reads the grid shapes `grid/show` understands into one internal form:
  bounds `[min-x min-y max-x max-y]` and a `(fn [[x y]] value)` cell reader.")

(defn flip
  "Swaps the two elements of a point: [x y] <-> [y x]"
  [[a b]]
  [b a])

(defn- extent
  "Bounds of a collection of points, or nil when empty"
  [points]
  (when (seq points)
    [(apply min (map first points))
     (apply min (map second points))
     (apply max (map first points))
     (apply max (map second points))]))

(defn- rows-bounds
  [widest rows]
  (when (and (pos? widest) (pos? rows))
    [0 0 (dec widest) (dec rows)]))

(defn- point? [p]
  (and (vector? p) (= 2 (count p)) (int? (first p)) (int? (second p))))

(defn- unknown-shape [grid why]
  (ex-info (str "grid/show doesn't know how to read "
                (if (nil? grid) "nil" (str "a " (.getName (class grid))))
                why
                ". Pass :bounds and :cell in the options.")
           {:type :aoc-clj-elf.grid/unknown-shape}))

(defn- check-points! [grid points]
  (when-let [p (first points)]
    (when-not (point? p)
      (throw (unknown-shape grid (str " of " (pr-str p) ": points must be [x y] (two ints)"))))))

(defn- default-accessors
  "Bounds and cell reader for the shapes `show` knows. Point maps and sets
  hold user points, so under `row-col?` they are flipped to internal form."
  [grid row-col?]
  (let [user (if row-col? flip identity)
        user-bounds (fn [points]
                      (when-let [[a b c d] (extent points)]
                        (if row-col? [b a d c] [a b c d])))]
    (cond
      (map? grid)
      (do (check-points! grid (keys grid))
          {:bounds (user-bounds (keys grid))
           :cell (fn [p] (get grid (user p)))})

      (set? grid)
      (do (check-points! grid grid)
          {:bounds (user-bounds grid)
           :cell (fn [p] (when (contains? grid (user p)) true))})

      (and (sequential? grid) (or (empty? grid) (string? (first grid))))
      (let [rows (vec grid)]
        {:bounds (rows-bounds (reduce max 0 (map count rows)) (count rows))
         :cell (fn [[x y]] (get (get rows y) x))})

      (and (sequential? grid) (sequential? (first grid)))
      (let [rows (mapv vec grid)]
        {:bounds (rows-bounds (reduce max 0 (map count rows)) (count rows))
         :cell (fn [[x y]] (get (get rows y) x))})

      :else
      (throw (unknown-shape grid "")))))

(defn accessors
  "Returns {:bounds [min-x min-y max-x max-y] :cell (fn [[x y]] value)} for a
  grid, always in internal [x y] form. :bounds is nil for an empty grid.
  Uses (:bounds opts) / (:cell opts) when given, calling them with the user's
  point convention (`:coords :row-col` means [row col] points and
  [min-row min-col max-row max-col] bounds)."
  [grid opts]
  (let [row-col? (= :row-col (:coords opts))
        user-bounds (:bounds opts)
        user-cell (:cell opts)
        defaults (when-not (and user-bounds user-cell)
                   (default-accessors grid row-col?))
        bounds (if user-bounds
                 (let [[a b c d :as b4] (user-bounds grid)]
                   (when b4
                     (if row-col? [b a d c] [a b c d])))
                 (:bounds defaults))
        cell (cond
               user-cell (if row-col?
                           (fn [p] (user-cell grid (flip p)))
                           (fn [p] (user-cell grid p)))
               :else (:cell defaults))]
    {:bounds bounds :cell cell}))
