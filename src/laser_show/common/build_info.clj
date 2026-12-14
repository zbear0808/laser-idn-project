(ns laser-show.common.build-info
  "What this build is: its version, as the jar's manifest records it.")

(defn- manifest-version
  []
  (some-> (class manifest-version) .getPackage .getImplementationVersion))

(def ^:private version-value
  (delay (or (manifest-version) "dev")))

(defn version
  "This build's version: the Implementation-Version build.clj writes into the
   uberjar's manifest, read once; \"dev\" off the jar, where no manifest has it."
  []
  @version-value)
