package sh.kettu.kit.remote

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.kettu.kit.core.KettuJson
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

/** What the store does with pairing records it can't read: no save may write over them. */
class KnownHostsUnreadTest {
    @TempDir
    lateinit var folder: File

    private val file get() = File(folder, "known_hosts.json")

    private fun host(number: Int, name: String = "Mac $number") = KnownHost(
        name = name,
        publicKey = ByteArray(32) { number.toByte() },
        addresses = listOf(DirectAddress("192.0.2.$number", 7000)),
        signingKey = ByteArray(32) { (100 + number).toByte() },
    )

    private fun write(vararg hosts: KnownHost): JsonObject {
        val store = KnownHostStore(file)
        hosts.forEach(store::save)
        return KettuJson.parseToJsonElement(file.readText()).jsonObject
    }

    private fun records(): List<JsonElement> =
        KettuJson.parseToJsonElement(file.readText()).jsonObject.getValue("hosts").jsonArray

    private fun JsonObject.with(key: String, value: JsonElement?) =
        JsonObject(if (value == null) this - key else this + (key to value))

    /** Three computers, the ones in [bad] with a number for their public key. Returns the bad records. */
    private fun damage(vararg bad: Int): List<JsonElement> {
        val root = write(host(1), host(2), host(3))
        val records = root.getValue("hosts").jsonArray.mapIndexed { index, record ->
            if (index + 1 in bad) record.jsonObject.with("publicKey", JsonPrimitive(7)) else record
        }
        file.writeText(root.with("hosts", JsonArray(records)).toString())
        return bad.map { records[it - 1] }
    }

    private fun truncate(keep: Double = 0.6): ByteArray {
        write(host(1), host(2), host(3))
        val cut = file.readBytes().let { it.copyOf((it.size * keep).toInt()) }
        file.writeBytes(cut)
        return cut
    }

    private fun kept(): List<File> =
        folder.listFiles().orEmpty().filter { it.name != file.name }.sortedBy { it.name }

    @Test
    fun `one bad record costs its own computer only`() {
        damage(2)
        val store = KnownHostStore(file)
        assertEquals(listOf("Mac 1", "Mac 3"), store.hosts.map { it.name })
        assertEquals(KnownHostStore.Unread(records = 1), store.unread.value)
    }

    @Test
    fun `a record without a name or with a short key is a bad one`() {
        val root = write(host(1), host(2), host(3))
        val all = root.getValue("hosts").jsonArray.map { it.jsonObject }
        file.writeText(
            root.with(
                "hosts",
                JsonArray(listOf(all[0].with("name", null), all[1].with("publicKey", JsonPrimitive("AAAA")), all[2])),
            ).toString(),
        )
        val store = KnownHostStore(file)
        assertEquals(listOf("Mac 3"), store.hosts.map { it.name })
        assertEquals(2, store.unread.value.records)
    }

    @Test
    fun `a save keeps the bad record as it is`() {
        val bad = damage(2)
        val store = KnownHostStore(file)
        store.save(host(1).copy(version = "9"))
        store.setDisplayName(host(3).id, "Desk")
        store.remove(host(1).id)
        assertTrue(records().containsAll(bad))
        val again = KnownHostStore(file)
        assertEquals(listOf("Desk"), again.hosts.map { it.effectiveName })
        assertEquals(1, again.unread.value.records)
    }

    @Test
    fun `with every record bad a save keeps them all`() {
        val bad = damage(1, 2, 3)
        val store = KnownHostStore(file)
        assertEquals(emptyList<KnownHost>(), store.hosts)
        assertEquals(3, store.unread.value.records)
        store.save(host(4))
        assertTrue(records().containsAll(bad))
        assertEquals(4, records().size)
    }

    @Test
    fun `pairing the same computer again replaces its bad record only`() {
        val bad = damage(1, 2)
        val store = KnownHostStore(file)
        store.savePaired(host(2))
        assertEquals(1, store.unread.value.records)
        assertTrue(bad[0] in records())
        assertFalse(bad[1] in records())
        assertEquals(setOf("Mac 2", "Mac 3"), KnownHostStore(file).hosts.map { it.name }.toSet())
    }

    @Test
    fun `pairing another computer leaves the bad record, of the same name too`() {
        val bad = damage(2)
        val store = KnownHostStore(file)
        store.savePaired(host(9, name = "Mac 2"))
        assertTrue(records().containsAll(bad))
        assertEquals(1, store.unread.value.records)
    }

    @Test
    fun `a pairing that is taken back leaves the bad record`() {
        val bad = damage(2)
        val store = KnownHostStore(file)
        // The connection saves the computer before the pairing is through.
        store.save(host(2))
        store.remove(host(2).id)
        assertTrue(records().containsAll(bad))
        assertEquals(1, store.unread.value.records)
    }

    @Test
    fun `a record with its key readable is known by it`() {
        val root = write(host(1), host(2))
        val all = root.getValue("hosts").jsonArray.map { it.jsonObject }
        val bad = all[1].with("name", null).with("signingKey", null)
        file.writeText(root.with("hosts", JsonArray(listOf(all[0], bad))).toString())
        val store = KnownHostStore(file)
        store.savePaired(host(3))
        assertTrue(bad in records())
        store.savePaired(host(2))
        assertFalse(bad in records())
        assertFalse(store.unread.value.any)
    }

    @Test
    fun `a file cut short is kept whole through a save`() {
        val cut = truncate()
        val store = KnownHostStore(file)
        assertEquals(emptyList<KnownHost>(), store.hosts)
        assertTrue(store.unread.value.file)
        assertArrayEquals(cut, kept().single().readBytes())
        store.save(host(8))
        assertArrayEquals(cut, kept().single().readBytes())
        // Also after the next launch, when the file itself reads fine.
        val again = KnownHostStore(file)
        assertEquals(listOf("Mac 8"), again.hosts.map { it.name })
        assertTrue(again.unread.value.file)
        assertArrayEquals(cut, kept().single().readBytes())
    }

    @Test
    fun `the kept file goes once the computers in it are paired again`() {
        truncate()
        val store = KnownHostStore(file)
        store.savePaired(host(1))
        assertTrue(store.unread.value.file)
        assertEquals(1, kept().size)
        // The cut left the keys of the first two.
        store.savePaired(host(2))
        assertFalse(store.unread.value.any)
        assertEquals(emptyList<File>(), kept())
        assertEquals(2, KnownHostStore(file).hosts.size)
    }

    @Test
    fun `a kept file that names no computer goes with the next pairing`() {
        file.writeText("not json at all")
        val store = KnownHostStore(file)
        assertTrue(store.unread.value.file)
        store.remove("nothing")
        assertEquals("not json at all", file.readText())
        store.savePaired(host(1))
        assertFalse(store.unread.value.any)
        assertEquals(emptyList<File>(), kept())
    }

    @Test
    fun `reading again finds the computers once the file is whole`() {
        val root = write(host(1), host(2))
        file.writeText("{")
        val store = KnownHostStore(file)
        store.reload()
        assertTrue(store.unread.value.file)
        assertEquals(1, kept().size)
        file.writeText(root.toString())
        store.reload()
        assertEquals(2, store.hosts.size)
        assertFalse(store.unread.value.any)
        assertEquals(emptyList<File>(), kept())
    }

    @Test
    fun `the kept file is as closed as the original`() {
        truncate()
        Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-------"))
        KnownHostStore(file)
        assertEquals(
            Files.getPosixFilePermissions(file.toPath()),
            Files.getPosixFilePermissions(kept().single().toPath()),
        )
    }

    @Test
    fun `without a copy nothing is written over the file`() {
        val cut = truncate()
        folder.setWritable(false)
        try {
            val store = KnownHostStore(file)
            assertThrows(Exception::class.java) { store.save(host(1)) }
            assertEquals(emptyList<KnownHost>(), store.hosts)
        } finally {
            folder.setWritable(true)
        }
        assertArrayEquals(cut, file.readBytes())
    }

    /** The records of the computers in the file, as they are written. */
    private fun recordsNamed(vararg names: String) =
        records().filter { (it.jsonObject["name"] as? JsonPrimitive)?.content in names }

    @Test
    fun `removing one bad record leaves the others as they are`() {
        damage(2)
        val good = recordsNamed("Mac 1", "Mac 3")
        val store = KnownHostStore(file)
        store.removeUnread()
        assertFalse(store.unread.value.any)
        assertEquals(good, records())
        assertEquals(listOf(file.name), folder.list().orEmpty().toList())
        val again = KnownHostStore(file)
        assertEquals(listOf(host(1), host(3)), again.hosts)
        assertFalse(again.unread.value.any)
    }

    @Test
    fun `removing two bad records leaves the third computer with its own name`() {
        damage(1, 3)
        val store = KnownHostStore(file)
        store.setDisplayName(host(2).id, "Desk")
        store.removeUnread()
        assertFalse(store.unread.value.any)
        val again = KnownHostStore(file)
        assertEquals(listOf(host(2).copy(displayName = "Desk")), again.hosts)
        assertFalse(again.unread.value.any)
    }

    @Test
    fun `removing a file cut short leaves the computer paired since`() {
        truncate()
        val store = KnownHostStore(file)
        store.savePaired(host(8))
        assertTrue(store.unread.value.file)
        store.removeUnread()
        assertFalse(store.unread.value.any)
        assertEquals(emptyList<File>(), kept())
        val again = KnownHostStore(file)
        assertEquals(listOf(host(8)), again.hosts)
        assertFalse(again.unread.value.any)
    }

    @Test
    fun `removing a file cut short before any pairing does not bring it back`() {
        truncate()
        val store = KnownHostStore(file)
        store.removeUnread()
        assertFalse(store.unread.value.any)
        val again = KnownHostStore(file)
        assertEquals(emptyList<KnownHost>(), again.hosts)
        assertFalse(again.unread.value.any)
        assertEquals(emptyList<File>(), kept())
    }

    @Test
    fun `removing reads a file that is whole again instead of clearing it`() {
        val root = write(host(1), host(2))
        file.writeText("{")
        val store = KnownHostStore(file)
        file.writeText(root.toString())
        store.removeUnread()
        assertEquals(listOf(host(1), host(2)), store.hosts)
        assertFalse(store.unread.value.any)
        assertEquals(listOf(host(1), host(2)), KnownHostStore(file).hosts)
    }

    @Test
    fun `a removal that can't be saved changes nothing`() {
        damage(2)
        val before = file.readText()
        val store = KnownHostStore(file)
        folder.setWritable(false)
        try {
            assertThrows(Exception::class.java) { store.removeUnread() }
            assertEquals(1, store.unread.value.records)
            assertEquals(listOf(host(1), host(3)), store.hosts)
        } finally {
            folder.setWritable(true)
        }
        assertEquals(before, file.readText())
        assertEquals(1, KnownHostStore(file).unread.value.records)
    }

    @Test
    fun `a kept file that can't be deleted is still unread`() {
        val cut = truncate()
        val store = KnownHostStore(file)
        store.savePaired(host(8))
        folder.setWritable(false)
        try {
            assertThrows(Exception::class.java) { store.removeUnread() }
            assertTrue(store.unread.value.file)
        } finally {
            folder.setWritable(true)
        }
        assertArrayEquals(cut, kept().single().readBytes())
        assertEquals(listOf(host(8)), KnownHostStore(file).hosts)
    }

    @Test
    fun `a first start has nothing unread`() {
        val store = KnownHostStore(file)
        assertFalse(store.unread.value.any)
        store.save(host(1))
        assertEquals(listOf(file.name), folder.list().orEmpty().toList())
    }
}
