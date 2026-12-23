package com.aungheinmin.notes.data

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.URLDecoder

/** Google Drive's files API for the appDataFolder space, kept in memory. */
private class FakeDriveServer {
    val files = mutableMapOf<String, Pair<String, ByteArray>>()
    val requests = mutableListOf<HttpRequest>()
    var nextId = 1
    var status: Int? = null

    suspend fun send(request: HttpRequest): HttpReply {
        requests += request
        status?.let { return HttpReply(it, ByteArray(0)) }
        val url = request.url
        val path = url.substringBefore('?')
        val id = path.substringAfterLast("/files").removePrefix("/")
        return when {
            request.method == "GET" && id.isEmpty() -> {
                val q = URLDecoder.decode(url.substringAfter("q=").substringBefore('&'), "UTF-8")
                val name = Regex("name = '([^']*)'").find(q)!!.groupValues[1]
                val ids = files.filterValues { it.first == name }.keys
                HttpReply(200, """{"files":[${ids.joinToString(",") { "{\"id\":\"$it\"}" }}]}""".toByteArray())
            }
            request.method == "GET" -> HttpReply(200, files.getValue(id).second)
            request.method == "POST" -> {
                val body = String(request.body!!, Charsets.ISO_8859_1)
                val boundary = request.headers.getValue("Content-Type").substringAfter("boundary=")
                val parts = body.split("--$boundary").map { it.substringAfter("\r\n\r\n").removeSuffix("\r\n") }
                val name = JSONObject(parts[1]).getString("name")
                files["f${nextId++}"] = name to parts[2].toByteArray(Charsets.ISO_8859_1)
                HttpReply(200, "{}".toByteArray())
            }
            request.method == "PATCH" && path.contains("/upload/") -> {
                files[id] = files.getValue(id).first to request.body!!
                HttpReply(200, "{}".toByteArray())
            }
            request.method == "PATCH" -> {
                files[id] = JSONObject(String(request.body!!)).getString("name") to files.getValue(id).second
                HttpReply(200, "{}".toByteArray())
            }
            request.method == "DELETE" -> {
                files.remove(id)
                HttpReply(204, ByteArray(0))
            }
            else -> HttpReply(400, ByteArray(0))
        }
    }
}

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class DriveFilesTest {
    private val server = FakeDriveServer()
    private val drive = HttpDriveFiles("token-1") { server.send(it) }

    @Test
    fun filesAreCreatedInTheHiddenFolderAndReadBack() = runBlocking {
        val bytes = byteArrayOf(0, 1, 2, -1, 10, 13)
        assertNull(drive.read("backup"))

        drive.write("backup", bytes, "application/gzip")

        assertArrayEquals(bytes, drive.read("backup"))
        val create = server.requests.single { it.method == "POST" }
        assertTrue(create.url.startsWith("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart"))
        assertTrue(String(create.body!!, Charsets.ISO_8859_1).contains("\"parents\":[\"appDataFolder\"]"))
        assertTrue(server.requests.all { it.headers["Authorization"] == "Bearer token-1" })
        assertTrue(server.requests.filter { it.method == "GET" && "alt=media" !in it.url }.all { "spaces=appDataFolder" in it.url })
    }

    @Test
    fun writingAgainReplacesTheContent() = runBlocking {
        drive.write("key", "one".toByteArray(), "application/json")
        drive.write("key", "two".toByteArray(), "application/json")

        assertEquals(1, server.files.size)
        assertEquals("two", String(drive.read("key")!!))
    }

    @Test
    fun replaceUploadsANewFileBeforeDeletingTheOldOnes() = runBlocking {
        drive.write("backup", "older".toByteArray(), "application/gzip")
        server.requests.clear()

        drive.replace("backup", "newer".toByteArray(), "application/gzip")

        assertEquals("newer", String(drive.read("backup")!!))
        assertEquals(1, server.files.size)
        val methods = server.requests.map { it.method }
        assertTrue(methods.indexOf("POST") < methods.indexOf("DELETE"))
        assertTrue(server.requests.none { it.method == "PATCH" })

        drive.deleteNamed("backup")
        assertNull(drive.read("backup"))
    }

    @Test
    fun myDriveItemsAreMadeMovedAndTrashedById() = runBlocking {
        val sent = mutableListOf<HttpRequest>()
        val myDrive = HttpDriveFiles("token-1") {
            sent += it
            HttpReply(200, """{"id":"x"}""".toByteArray())
        }

        assertEquals("x", myDrive.createFolder("Notes", null))
        assertEquals("x", myDrive.createFile("Plan.txt", "x", "hi".toByteArray(), "text/plain; charset=UTF-8"))
        myDrive.updateMetadata("f", "New.txt", "a", "b")
        myDrive.trash("f")

        val (folder, file, update, trash) = sent
        val folderJson = JSONObject(String(folder.body!!))
        assertEquals("application/vnd.google-apps.folder", folderJson.getString("mimeType"))
        assertEquals("root", folderJson.getJSONArray("parents").getString(0))
        assertTrue(String(file.body!!).contains("Content-Type: text/plain; charset=UTF-8\r\n\r\nhi"))
        assertTrue(file.url.startsWith("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart"))
        assertEquals("PATCH", update.method)
        assertTrue(update.url.endsWith("/files/f?fields=id&addParents=b&removeParents=a"))
        assertEquals(false, JSONObject(String(update.body!!)).getBoolean("trashed"))
        assertEquals(true, JSONObject(String(trash.body!!)).getBoolean("trashed"))
    }

    @Test
    fun takenBackAccessIsReported() {
        server.status = 401
        val e = assertThrows(DriveException::class.java) { runBlocking { drive.read("backup") } }
        assertEquals(401, e.status)
    }
}
