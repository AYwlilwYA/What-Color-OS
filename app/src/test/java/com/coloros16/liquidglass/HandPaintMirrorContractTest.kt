package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.HandPaintMirror
import com.coloros16.liquidglass.engine.HandPaintSource
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HandPaintMirrorContractTest {

    private lateinit var root: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("lg-handpaint-mirror").toFile()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun layout(style: String, id: String, body: String, mtime: Long): File {
        val dir = File(File(root, style), id)
        dir.mkdirs()
        val file = File(dir, HandPaintMirror.LAYOUT_FILE)
        file.writeText(body)
        file.setLastModified(mtime)
        return file
    }

    private fun json(index: String, bytes: Int = 8, mtime: Long = 0L): File {
        val dir = File(File(root, HandPaintMirror.HANDPAINT_DIR), index)
        dir.mkdirs()
        val file = File(dir, HandPaintMirror.JSON_FILE)
        file.writeText("x".repeat(bytes))
        if (mtime > 0L) {
            file.setLastModified(mtime)
            // 无布局时的回退按目录 mtime 取最新，文件 mtime 不参与；两者都钉住才不随机。
            dir.setLastModified(mtime)
        }
        return file
    }

    private fun handPaintLayout(index: Int): String =
        "<HandPaintLayout gravity=\"center\" height=\"180\" width=\"180\" index=\"$index\" />"

    @Test
    fun picksJsonNamedByNewestLayout() {
        layout("0", "1000", handPaintLayout(444), 1_000L)
        val older = json("444")
        layout("0", "1001", handPaintLayout(555), 2_000L)
        val newer = json("555")

        val pick = HandPaintMirror.pick(root)
        assertNotNull(pick)
        assertEquals(555, pick!!.index)
        assertEquals(newer.absolutePath, pick.json.absolutePath)
        assertTrue(older.exists())
    }

    @Test
    fun newestLayoutWithoutHandPaintRejectsStaleSnapshot() {
        layout("0", "1000", handPaintLayout(444), 1_000L)
        json("444")
        layout("0", "1001", "<TimeView textSize=\"54\" />", 2_000L)

        assertNull(HandPaintMirror.pick(root))
    }

    @Test
    fun missingJsonForLayoutIndexReturnsNull() {
        layout("0", "1000", handPaintLayout(777), 1_000L)

        assertNull(HandPaintMirror.pick(root))
    }

    @Test
    fun fallsBackToNewestHandPaintDirWithoutLayouts() {
        json("11", bytes = 8, mtime = 1_000L)
        val newest = json("22", bytes = 16, mtime = 2_000L)

        val pick = HandPaintMirror.pick(root)
        assertNotNull(pick)
        assertEquals(22, pick!!.index)
        assertEquals(newest.absolutePath, pick.json.absolutePath)
    }

    @Test
    fun indexAttributeNotFirstIsStillParsed() {
        layout(
            "0",
            "1000",
            "<HandPaintLayout height=\"180\" supportIndex=\"true\" index=\"12345\" width=\"180\" />",
            1_000L,
        )
        val target = json("12345")

        val pick = HandPaintMirror.pick(root)
        assertNotNull(pick)
        assertEquals(12345, pick!!.index)
        assertEquals(target.absolutePath, pick.json.absolutePath)
    }

    @Test
    fun newestLayoutWinsAcrossStyleDirs() {
        layout("0", "1000", handPaintLayout(1), 1_000L)
        json("1")
        layout("3", "2000", handPaintLayout(2), 2_000L)
        val newer = json("2")

        val pick = HandPaintMirror.pick(root)
        assertNotNull(pick)
        assertEquals(2, pick!!.index)
        assertEquals(newer.absolutePath, pick.json.absolutePath)
    }

    @Test
    fun emptyRootReturnsNull() {
        assertNull(HandPaintMirror.pick(root))
        assertNull(HandPaintMirror.pick(File(root, "not-created")))
    }

    @Test
    fun layoutWithoutIndexReturnsNull() {
        layout("0", "1000", "<HandPaintLayout height=\"180\" width=\"180\" />", 1_000L)
        json("555")

        assertNull(HandPaintMirror.pick(root))
    }

    @Test
    fun deviceStyleDoesNotCollideWithPresetOrLayoutRange() {
        assertTrue(HandPaintSource.DEVICE_STYLE !in HandPaintSource.FIRST_STYLE..HandPaintSource.LAST_STYLE)
        assertTrue(
            HandPaintSource.DEVICE_STYLE !in
                HandPaintSource.LAYOUT_INDEX_MIN..HandPaintSource.LAYOUT_INDEX_MAX,
        )
        assertTrue(HandPaintSource.MIRROR_ROOT_PATHS.isNotEmpty())
        assertTrue(HandPaintSource.MIRROR_ROOT_PATHS.all { it.endsWith("/files/aod") })
    }
}
