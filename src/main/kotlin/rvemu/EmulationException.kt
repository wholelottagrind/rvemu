package rvemu

/** Invalid guest input or an operation outside the supported machine. */
class EmulationException(message: String) : RuntimeException(message)
