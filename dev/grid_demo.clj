(ns grid-demo
  "Try the grid visualiser: `bb grid-demo`. Needs Ghostty (or a terminal inside
  it) to step through; elsewhere the frames are printed as plain text."
  (:require [aoc-clj-elf.debug :as debug :refer [dbg]]
            [aoc-clj-elf.grid :as grid :refer [show]]
            [aoc-clj-elf.grid.term :as term]))

;; `show` decides at load time, so debugging must be on before the code below
;; is read
(swap! debug/settings assoc :enabled? true)

(def lab
  ["....#....."
   ".........#"
   ".........."
   "..#......."
   ".......#.."
   ".........."
   ".#..^....."
   "........#."
   "#........."
   "......#..."])

(def turn {[0 -1] [1 0], [1 0] [0 1], [0 1] [-1 0], [-1 0] [0 -1]})

(defn- start-of [rows]
  (first (for [[y row] (map-indexed vector rows)
               [x c] (map-indexed vector row)
               :when (= c \^)]
           [x y])))

(defn walk-guard
  "Walks the guard until it leaves the map, showing every step"
  []
  (let [h (count lab)
        w (count (first lab))
        wall? (fn [[x y]] (= \# (get-in lab [y x])))]
    (loop [pos (start-of lab), dir [0 -1], visited #{}, i 0]
      (show lab {:layers [{:points visited :char \X :color :grey}
                          {:points #{pos} :char \^ :color :red :label "guard"}]
                 :info {:step i :pos pos :dir dir}
                 :delay-ms 100})
      (println "guard at" pos "facing" dir)
      (let [next-pos (mapv + pos dir)
            [x y] next-pos]
        (cond
          (not (and (< -1 x w) (< -1 y h))) (dbg (count (conj visited pos)))
          (wall? next-pos) (recur pos (turn dir) visited (inc i))
          :else (recur next-pos dir (conj visited pos) (inc i)))))))

(def size 200)

(defn spread
  "Grows a flood fill from the middle of a size x size grid, showing every
  few rounds, as an image"
  [rounds]
  (loop [seen #{[(quot size 2) (quot size 2)]}
         frontier [[(quot size 2) (quot size 2)]]
         i 0]
    (when (< i rounds)
      (let [fresh (distinct
                   (for [[x y] frontier
                         [dx dy] [[1 0] [-1 0] [0 1] [0 -1]]
                         :let [p [(+ x dx) (+ y dy)]]
                         :when (and (< -1 (first p) size) (< -1 (second p) size)
                                    (not (seen p)))]
                     p))
            seen (into seen fresh)]
        (show #{} {:mode :pixels
                   :bounds (constantly [0 0 (dec size) (dec size)])
                   :layers [{:points seen :color [80 140 240] :label "filled"}
                            {:points fresh :color :orange :label "edge"}]
                   :info {:round i :cells (count seen)}})
        (recur seen fresh (inc i))))))

(defn -main [& _]
  (let [tty? (term/available?)]
    (grid/with-session {:term (when tty? (term/open))}
      (walk-guard)
      ;; a 200 x 200 frame is 200 lines of text without a terminal
      (if tty?
        (spread 50)
        (println "(skipping the pixel demo: it needs a terminal)")))))
