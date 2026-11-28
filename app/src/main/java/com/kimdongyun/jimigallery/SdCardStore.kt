package com.kimdongyun.jimigallery

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.kimdongyun.jimigallery.core.PhotoInfo
import com.kimdongyun.jimigallery.core.TextUtil

/**
 * SAF 로 사용자가 한 번 지정한 폴더(SD 카드 등) 아래에 주제별 폴더를 만들고 사진을 복사한다.
 * 원본 삭제는 MediaStore 삭제 요청으로 따로 처리한다(복사 성공 뒤에만).
 */
class SdCardStore(private val ctx: Context, private val treeUri: Uri) {

    private val resolver = ctx.contentResolver
    private val treeDocId: String = DocumentsContract.getTreeDocumentId(treeUri)

    fun rootUri(): Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)

    private fun childUriOf(parent: Uri): Uri =
        DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, DocumentsContract.getDocumentId(parent))

    fun listTopFolders(): List<String> {
        val names = ArrayList<String>()
        try {
            resolver.query(
                childUriOf(rootUri()),
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val mime = c.getString(2)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        names.add(c.getString(1) ?: continue)
                    }
                }
            }
        } catch (e: Exception) {
            // 권한이 풀렸거나 접근 불가
        }
        return names.sorted()
    }

    private fun children(parent: Uri): Map<String, Uri> {
        val map = LinkedHashMap<String, Uri>()
        try {
            resolver.query(
                childUriOf(parent),
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val docId = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    map[name] = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                }
            }
        } catch (e: Exception) {
            // 무시
        }
        return map
    }

    fun ensureDir(name: String): Uri? {
        val safe = TextUtil.sanitizeFileName(name, "정리함")
        val root = rootUri()
        val existing = children(root)
        existing[safe]?.let { return it }
        return try {
            DocumentsContract.createDocument(resolver, root, DocumentsContract.Document.MIME_TYPE_DIR, safe)
        } catch (e: Exception) {
            null
        }
    }

    /** 사진을 폴더로 복사한다. 성공하면 만들어진 문서 URI 와 최종 파일 이름. */
    fun copyPhoto(photo: PhotoInfo, folder: String): Pair<Uri, String>? {
        val dir = ensureDir(folder) ?: return null
        val used = children(dir).keys
        val finalName = TextUtil.uniqueName(TextUtil.sanitizeFileName(photo.name, "photo_${photo.id}.jpg"), used)
        val mime = if (photo.mime.startsWith("image/")) photo.mime else "image/jpeg"
        val doc = try {
            DocumentsContract.createDocument(resolver, dir, mime, finalName)
        } catch (e: Exception) {
            null
        } ?: return null
        return try {
            val input = resolver.openInputStream(Uri.parse(photo.uriString))
                ?: return null
            input.use { ins ->
                resolver.openOutputStream(doc, "w")?.use { outs ->
                    ins.copyTo(outs, 64 * 1024)
                } ?: return null
            }
            doc to finalName
        } catch (e: Exception) {
            // 실패하면 빈 문서를 지운다
            runCatching { DocumentsContract.deleteDocument(resolver, doc) }
            null
        }
    }

    fun totalBytes(): Long {
        var total = 0L
        try {
            walk(rootUri(), 0) { size -> total += size }
        } catch (e: Exception) {
            // 무시
        }
        return total
    }

    private fun walk(dir: Uri, depth: Int, onFile: (Long) -> Unit) {
        if (depth > 4) return
        try {
            resolver.query(
                childUriOf(dir),
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val mime = c.getString(1) ?: ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        val id = c.getString(0) ?: continue
                        walk(DocumentsContract.buildDocumentUriUsingTree(treeUri, id), depth + 1, onFile)
                    } else {
                        onFile(c.getLong(2))
                    }
                }
            }
        } catch (e: Exception) {
            // 무시
        }
    }
}
