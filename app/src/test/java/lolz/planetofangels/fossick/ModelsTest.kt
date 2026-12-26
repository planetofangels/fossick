package lolz.planetofangels.fossick

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ModelsTest {
    @Test fun readsTheList() {
        val script = """x=[{model:"a-1",modelName:"GPT-9",modelVariant:"Big",availableTo:[r.ac.Pro]},{model:"b",modelName:"Claude",modelVariant:"Tiny 9",
            availableTo:[r.ac.Free,r.ac.Pro],inputImageSupport:{isAvailable:!0,limits:{n:3}}},{model:"c",modelName:"GPT-9",modelVariant:"mini",availableTo:[r.ac.Free]},
            {model:"d",modelName:"Open {x",modelVariant:null,availableTo:[r.ac.Internal,r.ac.Free],isOpenSource:!0}],y={model:"old",upgradeModel:"b"}"""
        val got = Models.parse(script)
        assertEquals(listOf("open {x", "tiny 9", "9 mini"), got.map { it.key })
        assertEquals(listOf(false, true, false), got.map { it.pictures })
        assertEquals(listOf(true, false, false), got.map { it.open })
        assertTrue(Models.parse("nothing here").isEmpty())
    }

    @Test fun readsTheRealPage() {
        val file = System.getenv("DUCK_JS")?.let(::File)
        org.junit.Assume.assumeTrue(file != null)
        val got = Models.parse(file!!.readText())
        println("models: " + got.map { "${it.key} open=${it.open} pictures=${it.pictures}" })
        assertEquals(Models.all.map { Triple(it.name, it.open, it.pictures) }.toSet(), got.map { Triple(it.name, it.open, it.pictures) }.toSet())
        assertEquals(Models.all.map { it.key }.toSet(), got.map { it.key }.toSet())
    }
}
