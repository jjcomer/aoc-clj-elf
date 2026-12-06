(ns aoc-clj-elf.grid.pixels
  "Pixel mode: a frame as raw RGB bytes (`rgb-bytes`) and as a Kitty graphics
  protocol string (`kitty`), sized to the terminal with `fit`."
  (:require [aoc-clj-elf.grid.frame :as frame])
  (:import (java.util Base64)
           (java.util.zip Deflater)))

(def palette
  "Colours for values and layers without one of their own"
  [[230 70 70] [80 200 90] [90 140 240] [235 210 70]
   [210 100 210] [80 210 220] [245 150 50] [150 100 60]
   [160 120 230] [120 230 170] [240 130 160] [170 190 60]])

(def ^:private outside [20 20 50])

(def ^:private border [110 110 130])

(def max-pixels
  "Most cells drawn as an image; bigger frames are drawn as text"
  4000000)

(defn too-large?
  "True when a frame of `[w h]` cells (see `frame/size`) is more than
  `max-pixels` cells"
  [[w h]]
  (> (*' w h) max-pixels))

(defn colour-of
  "Default [r g b] for a cell value"
  [v]
  (cond
    (nil? v) [0 0 0]
    (or (false? v) (= \. v)) [40 40 40]
    (or (true? v) (= \# v)) [255 255 255]
    :else (nth palette (mod (hash v) (count palette)))))

(defn rgb-bytes
  "One pixel per cell over the frame's bounds, row-major RGB. Overlay colours
  win over the base colour (`:color` of `opts`, else `colour-of`). With
  `:border` in `opts`, the grid is framed in a ring of border pixels."
  [{:keys [grid-bounds cell overlay] :as prepared} opts]
  (let [{:keys [cols rows]} (frame/layout prepared opts)
        cols (vec cols)
        rows (vec rows)
        w (count cols)
        h (count rows)
        [gx0 gy0 gx1 gy1] (or grid-bounds [1 1 0 0])
        color-fn (:color opts)
        out (byte-array (* w h 3))
        put! (fn [i [r g b]]
               (aset-byte out i (unchecked-byte r))
               (aset-byte out (+ i 1) (unchecked-byte g))
               (aset-byte out (+ i 2) (unchecked-byte b)))]
    (dotimes [r h]
      (let [row (nth rows r)]
        (dotimes [c w]
          (let [p (frame/at prepared (nth cols c) row)
                o (when (and (vector? p) (seq overlay)) (get overlay p))
                colour (cond
                         o (or (some-> (:color o) frame/rgb)
                               (nth palette (mod (:layer o) (count palette))))
                         (char? p) border
                         (nil? p) outside
                         (let [[x y] p] (and (<= gx0 x gx1) (<= gy0 y gy1)))
                         (let [v (cell p)]
                           (or (some-> color-fn (apply [v]) frame/rgb)
                               (colour-of v)))
                         :else outside)]
            (put! (* 3 (+ (* r w) c)) colour)))))
    {:bytes out :width w :height h}))

(defn fit
  "[c r] terminal columns and rows to show a `w`x`h` image in an area of
  `cols`x`rows`, as large as fits, with square cells (a cell is taken to be
  twice as tall as wide)"
  [[w h] [cols rows]]
  (let [r (-> (min rows (/ (* cols h) (* 2 w))) long (max 1))
        c (-> (Math/round (double (/ (* 2 r w) h))) (min cols) (max 1))]
    [(long c) r]))

(def ^:private esc "\u001b_G")
(def ^:private st "\u001b\\")
(def ^:private chunk-size 4096)

(defn- deflate [^bytes data]
  (let [d (Deflater.)
        out (java.io.ByteArrayOutputStream.)
        buf (byte-array 65536)]
    (.setInput d data)
    (.finish d)
    (while (not (.finished d))
      (.write out buf 0 (.deflate d buf)))
    (.end d)
    (.toByteArray out)))

(defn kitty
  "The Kitty graphics escape sequence that replaces image 1 with `image`
  shown over `cols` x `rows` terminal cells, cursor left where it was"
  [{:keys [bytes width height]} {:keys [cols rows]}]
  (let [data (.encodeToString (Base64/getEncoder) ^bytes (deflate bytes))
        chunks (mapv #(subs data % (min (count data) (+ % chunk-size)))
                     (range 0 (count data) chunk-size))
        n (count chunks)]
    (str esc "a=d,d=I,i=1,q=2" st
         (apply str
                (map-indexed
                 (fn [i chunk]
                   (let [m (if (= i (dec n)) 0 1)]
                     (str esc
                          (if (zero? i)
                            (str "a=T,f=24,o=z,s=" width ",v=" height ",i=1,q=2,C=1,c=" cols
                                 ",r=" rows ",m=" m)
                            (str "m=" m))
                          ";" chunk st)))
                 chunks)))))
