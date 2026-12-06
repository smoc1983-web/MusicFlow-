# Only AndroidTest R8: Error Prone's CLASS-retained IncompatibleModifiers
# annotation refers to the javac annotation-processing enum. Android never
# runs the compiler checker. Do not mask other missing runtime dependencies.
# https://github.com/google/error-prone/issues/2122
-dontwarn javax.lang.model.element.Modifier
