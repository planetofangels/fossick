package lolz.planetofangels.fossick

// Mozilla's translation engine and CLD2, built by engine/build.sh. Text and paths are UTF-8.
object Engine {
    init { System.loadLibrary("engine") }

    external fun start(workers: Int)
    external fun stop()
    external fun load(model: ByteArray, lex: ByteArray, source: ByteArray, target: ByteArray): Long
    external fun free(model: Long)
    external fun translate(first: Long, second: Long, texts: Array<ByteArray>): Array<ByteArray>
    external fun detect(text: ByteArray): String?
    external fun unpack(from: ByteArray, to: ByteArray): Boolean
}
