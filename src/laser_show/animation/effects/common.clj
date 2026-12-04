(ns laser-show.animation.effects.common
  "Common utility functions shared across effect implementations.
   Extracted to avoid code duplication.
   
   NOTE: Colors are now NORMALIZED (0.0-1.0), not 8-bit (0-255).
   Use clamp-normalized for color values, not clamp-byte.
   
   For blanked? checking, use t/blanked? from laser-show.animation.types."
  )

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn clamp-normalized
  "Clamp a value to valid normalized range (0.0-1.0), as u/clamp does a
   double (NaN stays NaN), with nothing boxed.
   Used for color channel values."
  ^double [^double v]
  (if (< v 0.0) 0.0 (if (> v 1.0) 1.0 v)))
