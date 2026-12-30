package com.coredj.dl

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

class Existing(val uri: Uri, val name: String, val size: Long)
class SharedFile(val uri: Uri, val size: Long)

private const val FOLDER = "Music/DJ Downloads"
private val MIME = listOf("audio/mpeg", "audio/flac", "audio/x-aiff")

/**
 * Finished downloads and shared files, through Android's storage APIs only: a MediaStore folder, or
 * folders the user picked. Everything here can block, so call it off the main thread.
 */
class Storage(private val context: Context) {
    private val cr get() = context.contentResolver

    /** Keeps the source's name, minus characters Android storage can't hold. */
    fun clean(name: String): String {
        val dot = name.lastIndexOf('.')
        val ext = if (dot > 0) name.substring(dot) else ""
        val stem = if (dot > 0) name.substring(0, dot) else name
        val safe = stem.map { if (it < ' ' || it in "\\/:*?\"<>|") '_' else it }.joinToString("").trim().trimStart('.')
        return safe.ifEmpty { "Untitled" }.take(180) + ext
    }

    fun available(tree: String): Boolean =
        tree.isEmpty() || cr.persistedUriPermissions.any { it.uri.toString() == tree && it.isWritePermission }

    fun find(tree: String, name: String): Existing? {
        if (tree.isNotEmpty()) return children(Uri.parse(tree), root(tree)).find { it.name.equals(name, true) }?.let { Existing(it.uri, it.name, it.size) }
        cr.query(
            Media.EXTERNAL_CONTENT_URI, arrayOf(Media._ID, Media.SIZE),
            "${Media.RELATIVE_PATH}=? AND ${Media.DISPLAY_NAME}=?", arrayOf("$FOLDER/", name), null
        )?.use { c ->
            if (c.moveToFirst()) return Existing(Uri.withAppendedPath(Media.EXTERNAL_CONTENT_URI, c.getLong(0).toString()), name, c.getLong(1))
        }
        return null
    }

    private fun free(tree: String, name: String): String {
        if (find(tree, name) == null) return name
        val dot = name.lastIndexOf('.')
        return (2..999).asSequence().map { "${name.substring(0, dot)} ($it)${name.substring(dot)}" }.first { find(tree, it) == null }
    }

    /** Copies a finished file into place. The old file goes only after the new one is complete. */
    fun save(tree: String, part: File, name: String, format: Int, replace: Boolean): Uri {
        val old = if (replace) find(tree, name) else null
        val target = free(tree, name)
        val uri = if (tree.isEmpty()) {
            cr.insert(Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(Media.DISPLAY_NAME, target)
                put(Media.MIME_TYPE, MIME[format])
                put(Media.RELATIVE_PATH, FOLDER)
                put(Media.IS_PENDING, 1)
            })
        } else {
            // A generic type stops the provider from adding its own extension to the name.
            DocumentsContract.createDocument(cr, root(tree), "application/octet-stream", target)
        } ?: throw IOException("Destination unavailable.")
        try {
            val out = cr.openOutputStream(uri, "w") ?: throw IOException("Destination unavailable.")
            out.use { o -> part.inputStream().use { it.copyTo(o, 256 * 1024) } }
            if (tree.isEmpty()) cr.update(uri, ContentValues().apply { put(Media.IS_PENDING, 0) }, null, null)
        } catch (e: IOException) {
            delete(uri)
            throw e
        }
        if (old == null) return uri
        if (!delete(old.uri)) return uri
        // Take over the name the old file had.
        return if (tree.isEmpty()) {
            cr.update(uri, ContentValues().apply { put(Media.DISPLAY_NAME, name) }, null, null)
            uri
        } else {
            DocumentsContract.renameDocument(cr, uri, name) ?: uri
        }
    }

    fun delete(uri: Uri): Boolean = try {
        if (uri.authority == MediaStore.AUTHORITY) cr.delete(uri, null, null) > 0 else DocumentsContract.deleteDocument(cr, uri)
    } catch (e: SecurityException) {
        false
    } catch (e: FileNotFoundException) {
        false
    } catch (e: IllegalArgumentException) {
        false
    }

    fun open(uri: Uri, format: Int): Intent =
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, MIME[format]).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    fun openFolder(tree: String): Intent {
        val doc = if (tree.isEmpty()) {
            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$FOLDER")
        } else root(tree)
        return Intent(Intent.ACTION_VIEW).setDataAndType(doc, Document.MIME_TYPE_DIR).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun label(tree: String): String =
        if (tree.isEmpty()) FOLDER else DocumentsContract.getTreeDocumentId(Uri.parse(tree)).substringAfter(':').ifEmpty { "Storage root" }

    /** The supported audio in a shared folder, by the path other people see. */
    fun scan(tree: String): Map<String, SharedFile> {
        val base = Uri.parse(tree)
        val found = LinkedHashMap<String, SharedFile>()
        val todo = ArrayDeque(listOf(root(tree) to label(tree).substringAfterLast('/')))
        while (todo.isNotEmpty() && found.size < 20_000) {
            val (dir, path) = todo.removeFirst()
            for (f in children(base, dir)) {
                val at = "$path\\${f.name}"
                if (f.folder) todo.add(f.uri to at)
                else if (f.size > 0 && f.name.substringAfterLast('.', "").lowercase() in setOf("mp3", "flac", "aiff", "aif")) found[at] = SharedFile(f.uri, f.size)
            }
        }
        return found
    }

    private class Child(val uri: Uri, val name: String, val size: Long, val folder: Boolean)

    private fun root(tree: String): Uri = Uri.parse(tree).let { DocumentsContract.buildDocumentUriUsingTree(it, DocumentsContract.getTreeDocumentId(it)) }

    private fun children(tree: Uri, dir: Uri): List<Child> = buildList {
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(dir))
        val cols = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE, Document.COLUMN_MIME_TYPE)
        cr.query(kids, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) add(
                Child(DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)), c.getString(1) ?: "", c.getLong(2), c.getString(3) == Document.MIME_TYPE_DIR)
            )
        }
    }
}
