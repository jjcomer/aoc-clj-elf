(ns aoc-clj-elf.grid.pixels-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [aoc-clj-elf.grid :as grid]
            [aoc-clj-elf.grid.frame :as frame]
            [aoc-clj-elf.grid.pixels :as pixels]
            [aoc-clj-elf.grid.term :as term]))

(defn- ubytes [^bytes bs] (mapv #(bit-and (long %) 0xff) bs))

(deftest colour-defaults
  (is (= [0 0 0] (pixels/colour-of nil)))
  (is (= [40 40 40] (pixels/colour-of \.)))
  (is (= [40 40 40] (pixels/colour-of false)))
  (is (= [255 255 255] (pixels/colour-of \#)))
  (is (= [255 255 255] (pixels/colour-of true)))
  (is (= (pixels/colour-of 7) (pixels/colour-of 7)))
  (is (not= [0 0 0] (pixels/colour-of :x))))

(deftest bytes-layout
  (let [{:keys [bytes width height]} (pixels/rgb-bytes (frame/prepare ["#." ".#"] {}) {})]
    (is (= [2 2] [width height]))
    (is (= 12 (alength ^bytes bytes)))
    (is (= [255 255 255 40 40 40] (take 6 (ubytes bytes))))))

(deftest overlay-colour
  (let [opts {:layers [{:points #{[1 0]} :color :red}]}
        {:keys [bytes]} (pixels/rgb-bytes (frame/prepare ["#."] opts) opts)]
    (is (= (frame/rgb :red) (subvec (ubytes bytes) 3 6)))))

(deftest layer-without-colour-uses-palette
  (let [opts {:layers [{:points #{[0 0]}} {:points #{[1 0]}}]}
        {:keys [bytes]} (pixels/rgb-bytes (frame/prepare ["#."] opts) opts)
        bs (ubytes bytes)]
    (is (not= (subvec bs 0 3) (subvec bs 3 6)))
    (is (not= [255 255 255] (subvec bs 0 3)))))

(deftest outside-and-base-colour-fn
  (let [opts {:color (fn [v] (when (= v \#) :blue))
              :layers [{:points #{[2 0]} :color :red}]}
        {:keys [bytes]} (pixels/rgb-bytes (frame/prepare ["#."] {:layers (:layers opts)}) opts)
        bs (ubytes bytes)]
    (is (= (frame/rgb :blue) (subvec bs 0 3)))
    (is (= [40 40 40] (subvec bs 3 6)))
    (is (= (frame/rgb :red) (subvec bs 6 9))))
  (let [opts {:layers [{:points #{[2 0]} :color :red}]}
        {:keys [bytes]} (pixels/rgb-bytes (frame/prepare ["#"] {:layers [{:points #{[2 0]} :color :red}]}) opts)]
    (is (= [20 20 50] (subvec (ubytes bytes) 3 6)))))

(deftest border-ring
  (let [opts {:border true}
        {:keys [bytes width height]} (pixels/rgb-bytes (frame/prepare ["#"] opts) opts)
        px (partition 3 (ubytes bytes))
        ring [110 110 130]]
    (is (= [3 3] [width height]))
    (is (= [255 255 255] (nth px 4)))
    (is (= (assoc (vec (repeat 9 ring)) 4 [255 255 255]) (mapv vec px)))))

(deftest border-gap-is-outside
  (let [opts {:border true :layers [{:points #{[1 0]} :color :red}]}
        {:keys [bytes width height]} (pixels/rgb-bytes (frame/prepare ["#"] opts) opts)
        px (mapv vec (partition 3 (ubytes bytes)))]
    (is (= [4 3] [width height]))
    (is (= [20 20 50] (nth px 3)))
    (is (= (frame/rgb :red) (nth px 7)))))

(deftest too-large-counts-border
  (is (false? (pixels/too-large? [2000 2000])))
  (is (true? (pixels/too-large? [2002 2002]))))

(defn- unkitty [s]
  (let [chunks (map second (re-seq #"\u001b_G[^;\u001b]*;([^\u001b]*)\u001b\\" s))
        raw (.decode (java.util.Base64/getDecoder) ^String (apply str chunks))
        in (java.util.zip.InflaterInputStream. (java.io.ByteArrayInputStream. raw))]
    (ubytes (.readAllBytes in))))

(deftest kitty-roundtrip
  (let [img (pixels/rgb-bytes (frame/prepare ["#." ".#"] {}) {})
        s (pixels/kitty img {:cols 4 :rows 2})]
    (is (str/starts-with? s "\u001b_Ga=d,d=I,i=1,q=2\u001b\\"))
    (is (= (ubytes (:bytes img)) (unkitty s)))
    (doseq [part ["f=24" "o=z" "s=2" "v=2" "i=1" "c=4" "r=2" "C=1"]]
      (is (str/includes? s part) part))))

(deftest kitty-chunks
  (let [rnd (java.util.Random. 1)
        bs (byte-array (* 200 200 3))
        _ (.nextBytes rnd bs)
        s (pixels/kitty {:bytes bs :width 200 :height 200} {:cols 40 :rows 20})
        cmds (re-seq #"\u001b_G([^;]*);([^\u001b]*)\u001b\\" s)
        data (rest cmds)]
    (is (> (count data) 3))
    (is (every? #(<= (count (nth % 2)) 4096) data))
    (is (= [true] (distinct (map #(str/includes? (second %) "m=1") (butlast data)))))
    (is (str/includes? (second (last data)) "m=0"))
    (is (= (ubytes bs) (unkitty s)))))

(deftest fit-keeps-cells-square
  (is (= [46 23] (pixels/fit [10 10] [80 23])))
  (is (= [80 2] (pixels/fit [200 10] [80 24])))
  (is (= [1 24] (pixels/fit [1 1000] [80 24])))
  (is (every? pos? (pixels/fit [1000 1] [80 24]))))

(deftest plain-pixels-falls-back-to-text
  (is (str/starts-with? (with-out-str (grid/show* ["#"] {:mode :pixels})) "┌─┐\n│#│\n")))

(deftest interactive-pixels-write
  (let [writes (atom [])
        t {:write #(swap! writes conj %) :read-key (constantly \space)
           :key-ready? (constantly false) :size (constantly [80 24])
           :enter! (constantly nil) :leave! (constantly nil)}]
    (try
      (swap! grid/session assoc :term t)
      (with-out-str (grid/show* ["##" "#."] {:mode :pixels}))
      (finally
        (with-out-str (grid/end-session!))
        (swap! grid/session assoc :term nil)))
    (let [w (first @writes)
          r 23]
      (is (str/starts-with? w (str term/sync-start term/home "\u001b_Ga=d")))
      (is (str/includes? w "c=46,r=23"))
      ;; below the image: clear the rest of the screen, then the status line
      (is (str/includes? w (str "\u001b[" (inc r) ";1H" term/clear-below "\u001b[K" "step 1")))
      (is (str/ends-with? w term/sync-end)))))

(deftest pixel-colour-fn-must-be-valid
  (let [opts {:color (constantly :purple)}]
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #":purple"
                          (pixels/rgb-bytes (frame/prepare ["#"] opts) opts))))
  (let [opts {:layers [{:points #{[0 0]} :color (constantly "red")}]}]
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"\"red\""
                          (pixels/rgb-bytes (frame/prepare ["#"] opts) opts))))
  (let [opts {:color (constantly :gray)}
        {:keys [bytes]} (pixels/rgb-bytes (frame/prepare ["#"] opts) opts)]
    (is (= [140 140 140] (ubytes bytes)))))

(deftest too-large-for-pixels-falls-back-to-text
  (let [writes (atom [])
        t {:write #(swap! writes conj %) :read-key (constantly \space)
           :key-ready? (constantly false) :size (constantly [80 24])
           :enter! (constantly nil) :leave! (constantly nil)}]
    (try
      (swap! grid/session assoc :term t)
      (with-out-str (grid/show* #{} {:mode :pixels
                                     :bounds (constantly [0 0 99999 99999])}))
      (finally
        (with-out-str (grid/end-session!))
        (swap! grid/session assoc :term nil)))
    (let [w (first @writes)]
      (is (some? w))
      (is (not (str/includes? (str w) "\u001b_G")))
      (is (str/includes? (str w) "step 1  (too large for pixels)")))))

(deftest pixel-image-sized-before-tail
  (let [writes (atom [])
        t {:write #(swap! writes conj %) :read-key (constantly \space)
           :key-ready? (constantly false) :size (constantly [80 24])
           :enter! (constantly nil) :leave! (constantly nil)}]
    (with-out-str
      (grid/with-session {:term t}
        (grid/show* ["##" "#."] {:mode :pixels})
        (println "hello")
        (grid/show* ["##" "#."] {:mode :pixels})))
    (is (str/includes? (second @writes) "c=46,r=23"))))
