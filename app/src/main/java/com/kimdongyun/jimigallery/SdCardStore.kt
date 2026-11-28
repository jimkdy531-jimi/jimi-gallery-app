package com.kimdongyun.jimigallery

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.kimdongyun.jimigallery.core.CopyDedupe
import com.kimdongyun.jimigallery.core.PhotoInfo
import com.kimdongyun.jimigallery.core.TextUtil

/**
 * SAF 로 사용자가 한 번 지정한 폴더(SD 카드 등) 아래에 주제별 폴더를 만들고 사진을 정리한다.
 * 원본 삭제는 MediaStore 삭제 요청으로 따로 처리한다(정리가 확인된 사진만).
 *
 * v1.0.3 의 두 가지 개선:
 *
 * 1) **같은 SD 카드 안의 사진은 복사하지 않고 즉시 이동한다** ([applyPhoto])
 *    - 지정한 폴더(treeUri) 안에 있는 원본(`DCIM/…`, `Pictures/…`)은 [DocumentsContract.moveDocument]
 *      로 대상 폴더로 위치만 옮긴다. 12GB 를 두 벌로 쓰지 않고, 시간도 훨씬 짧다.
 *    - 옮기지 못하면(예외·다른 볼륨) 예전처럼 [copyPhoto] 로 복사한다.
 *
 * 2) **중단됐던 적용을 다시 해도 중복을 만들지 않는다**
 *    - 폴더마다 자식 목록(이름·크기·문서 URI)을 한 번만 읽어 두고, 작업하며 갱신한다
 *      (4,000장이 넘는 폴더에서 매번 전체 목록을 다시 읽던 O(n²) 낭비도 없어진다).
 *    - 같은 이름 + 같은 크기의 파일이 이미 있으면 [ApplyResult.outcome] = ALREADY_THERE 로 건너뛴다.
 *    - 이전 실행이 남긴 중복 사본(`… (2).jpg`, 잘린 파일)은 [cleanupDuplicates] 로 정리한다.
 */
class SdCardStore(private val ctx: Context, private val treeUri: Uri) {

    /** 정리안 한 장을 적용한 결과. */
    data class ApplyResult(
        val outcome: Outcome,
        val name: String,
        /**
         * true 면 폰(또는 SD 카드의 옛 폴더)에 원본이 아직 남아 있어
         * 마지막 '원본 정리(삭제 확인창)' 대상이다.
         */
        val deleteOriginal: Boolean
    )

    enum class Outcome {
        /** 같은 SD 카드 안에서 폴더만 옮겼다(복사 없음). */
        MOVED_IN_SD,
        /** 다른 저장소에서 복사했다. */
        COPIED,
        /** 대상 폴더에 이미 같은 파일이 있어 건너뛰었다. */
        ALREADY_THERE,
        FAILED
    }

    /** 복사 한 장의 결과. */
    data class CopyResult(
        val uri: Uri,
        val name: String,
        /** true 면 이번에 쓰지 않고 '이미 복사된 파일'로 확인만 했다. */
        val skippedExisting: Boolean
    )

    private val resolver = ctx.contentResolver
    private val treeDocId: String = DocumentsContract.getTreeDocumentId(treeUri)

    /** 지정한 폴더가 볼륨 안에서 차지하는 경로(예: SD 루트면 "", `지미정리` 등). */
    private val treePathPrefix: String = treeDocId.substringAfter(':', "").trim('/')

    private data class Child(val size: Long, val uri: Uri)

    /** 폴더 하나의 캐시: 이름 → 파일(크기·URI) */
    private class FolderIndex {
        val files = LinkedHashMap<String, Child>()
        val sizes = HashMap<String, Long>()

        fun put(name: String, size: Long, uri: Uri) {
            files[name] = Child(size, uri)
            sizes[name] = size
        }

        fun remove(name: String) {
            files.remove(name)
            sizes.remove(name)
        }
    }

    /** treeUri 안에서 찾은 원본 문서 한 건. */
    private data class DocEntry(
        val docUri: Uri,
        val parentUri: Uri,
        val name: String,
        val size: Long
    )

    /** 폴더 이름 → 만들어진(또는 찾은) 폴더 문서 URI */
    private val dirUris = HashMap<String, Uri>()

    /** 폴더 문서 URI(문자열) → 그 안의 파일 목록 */
    private val folderIndex = HashMap<String, FolderIndex>()

    /** 폴더 문서 URI(문자열) → 하위 폴더 이름 → 문서 URI */
    private val subDirIndex = HashMap<String, LinkedHashMap<String, Uri>>()

    /** 볼륨 기준 상대 경로 → 같은 이름의 문서들 (SD 카드 안 원본 찾기) */
    private var pathIndex: HashMap<String, MutableList<DocEntry>>? = null

    /** 파일 이름 → 문서들 (경로가 조금 달라도 이름·크기로 찾는 보조 색인) */
    private var nameIndex: HashMap<String, MutableList<DocEntry>>? = null

    fun rootUri(): Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)

    private fun childUriOf(parent: Uri): Uri =
        DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, DocumentsContract.getDocumentId(parent))

    fun listTopFolders(): List<String> = subDirsOf(rootUri()).keys.sorted()

    // ------------------------------------------------------------------ 폴더 캐시
    /** 폴더 바로 아래 하위 폴더(이름 → 문서 URI). 처음 한 번만 실제로 조회한다. */
    private fun subDirsOf(parent: Uri): LinkedHashMap<String, Uri> =
        subDirIndex.getOrPut(parent.toString()) {
            val map = LinkedHashMap<String, Uri>()
            try {
                resolver.query(
                    childUriOf(parent),
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE
                    ),
                    null, null, null
                )?.use { c ->
                    while (c.moveToNext()) {
                        val mime = c.getString(2)
                        if (mime != DocumentsContract.Document.MIME_TYPE_DIR) continue
                        val docId = c.getString(0) ?: continue
                        val name = c.getString(1) ?: continue
                        map[name] = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    }
                }
            } catch (e: Exception) {
                // 권한이 풀렸거나 접근 불가
            }
            map
        }

    /** 폴더 안의 파일 목록. 처음 한 번만 실제로 조회하고, 이후에는 작업하며 갱신한 캐시를 쓴다. */
    private fun filesOf(dir: Uri): FolderIndex =
        folderIndex.getOrPut(dir.toString()) {
            val index = FolderIndex()
            try {
                resolver.query(
                    childUriOf(dir),
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE
                    ),
                    null, null, null
                )?.use { c ->
                    while (c.moveToNext()) {
                        val mime = c.getString(2)
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                        val docId = c.getString(0) ?: continue
                        val name = c.getString(1) ?: continue
                        index.put(
                            name,
                            c.getLong(3),
                            DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        )
                    }
                }
            } catch (e: Exception) {
                // 무시 — 빈 목록으로 두고 복사한다
            }
            index
        }

    fun ensureDir(name: String): Uri? {
        val safe = TextUtil.sanitizeFileName(name, "정리함")
        dirUris[safe]?.let { return it }
        val root = rootUri()
        val uri = subDirsOf(root)[safe] ?: try {
            DocumentsContract.createDocument(resolver, root, DocumentsContract.Document.MIME_TYPE_DIR, safe)
        } catch (e: Exception) {
            null
        }
        if (uri != null) {
            dirUris[safe] = uri
            subDirIndex.getOrPut(uri.toString()) { LinkedHashMap() }
        }
        return uri
    }

    // ------------------------------------------------------------------ SD 카드 안 원본 색인
    /**
     * treeUri 아래 모든 폴더를 한 번 훑어 '볼륨 기준 경로 + 파일 이름 → 문서' 색인을 만든다.
     * 같은 SD 카드 안의 사진을 복사 없이 옮기려면 원본의 문서 URI 와 부모 폴더 URI 가 필요하다.
     */
    private fun ensureSourceIndex() {
        if (pathIndex != null) return
        val byPath = HashMap<String, MutableList<DocEntry>>()
        val byName = HashMap<String, MutableList<DocEntry>>()
        var seen = 0
        val stack = ArrayDeque<Pair<Uri, String>>()   // (폴더 URI, 볼륨 기준 상대 경로)
        stack.add(rootUri() to treePathPrefix)
        while (stack.isNotEmpty() && seen < MAX_INDEX_FILES) {
            val (dir, relPath) = stack.removeLast()
            val childUri = childUriOf(dir)
            try {
                resolver.query(
                    childUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE
                    ),
                    null, null, null
                )?.use { c ->
                    while (c.moveToNext()) {
                        val docId = c.getString(0) ?: continue
                        val name = c.getString(1) ?: continue
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                            val childRel = if (relPath.isEmpty()) name else "$relPath/$name"
                            stack.add(docUri to childRel)
                        } else {
                            seen++
                            val entry = DocEntry(docUri, dir, name, c.getLong(3))
                            val key = if (relPath.isEmpty()) name else "$relPath/$name"
                            byPath.getOrPut(key) { ArrayList(1) }.add(entry)
                            byName.getOrPut(name) { ArrayList(1) }.add(entry)
                        }
                    }
                }
            } catch (e: Exception) {
                // 접근할 수 없는 폴더는 건너뛴다
            }
        }
        pathIndex = byPath
        nameIndex = byName
    }

    /**
     * 이 사진의 원본이 지정한 폴더 안(SD 카드)에 있는지 찾는다.
     * MediaStore 의 상대 경로(`DCIM/Camera/`)와 파일 이름이 같고 크기도 맞는 문서를 우선 쓰고,
     * 경로가 조금 달라도 이름·크기가 유일하게 맞으면 그 문서를 쓴다.
     */
    fun findSourceDocument(photo: PhotoInfo): SourceDocument? {
        ensureSourceIndex()
        val paths = pathIndex ?: return null
        val dir = photo.relPath.trim('/')
        val key = (if (dir.isEmpty()) "" else "$dir/") + photo.name
        val exact = paths[key]?.firstOrNull { sizeMatches(it.size, photo.size) }
        if (exact != null) return SourceDocument(exact.docUri, exact.parentUri, exact.name)
        val candidates = nameIndex?.get(photo.name)
            ?.filter { sizeMatches(it.size, photo.size) }
            ?: return null
        if (candidates.size != 1) return null
        val only = candidates[0]
        return SourceDocument(only.docUri, only.parentUri, only.name)
    }

    /** 지정한 폴더 안에서 찾은 원본 문서(L. moveDocument 입력). */
    data class SourceDocument(val docUri: Uri, val parentUri: Uri, val name: String)

    private fun sizeMatches(indexed: Long, photoSize: Long): Boolean =
        indexed <= 0 || photoSize <= 0 || indexed == photoSize

    // ------------------------------------------------------------------ 적용(이동/복사)
    /**
     * 정리안 한 장을 대상 폴더로 옮긴다.
     *
     * 1) 대상 폴더에 같은 이름·같은 크기의 파일이 이미 있으면 건너뛴다([Outcome.ALREADY_THERE]).
     *    이때 그 파일이 곧 이 사진(대상 폴더 안에 있는 사진)이 아니면 옛 폴더의 사본은 정리 대상으로 알린다.
     * 2) 원본이 같은 SD 카드(지정 폴더) 안에 있으면 [DocumentsContract.moveDocument] 로 **복사 없이 이동**한다.
     * 3) 옮길 수 없으면(다른 볼륨·예외) [copyPhoto] 로 복사한다.
     */
    fun applyPhoto(photo: PhotoInfo, folder: String): ApplyResult {
        val dir = ensureDir(folder) ?: return ApplyResult(Outcome.FAILED, "", false)
        val index = filesOf(dir)
        val base = TextUtil.sanitizeFileName(photo.name, "photo_${photo.id}.jpg")
        val decision = CopyDedupe.decide(base, photo.size, index.sizes)
        val source = findSourceDocument(photo)
        val sourceIsTargetCopy = source != null && source.parentUri.toString() == dir.toString()

        if (decision.skip) {
            return ApplyResult(
                outcome = Outcome.ALREADY_THERE,
                name = decision.finalName,
                // 대상 폴더 안의 그 파일 자체를 지우면 안 된다 — 옛 폴더의 사본만 정리 대상.
                deleteOriginal = !sourceIsTargetCopy
            )
        }

        if (source != null && !sourceIsTargetCopy) {
            val moved = runCatching {
                DocumentsContract.moveDocument(resolver, source.docUri, source.parentUri, dir)
            }.getOrNull()
            if (moved != null) {
                index.put(source.name, photo.size, moved)
                return ApplyResult(Outcome.MOVED_IN_SD, source.name, deleteOriginal = false)
            }
            // 이동 실패 — 아래 복사로 넘어간다.
        }

        val copied = writeCopy(photo, dir, index, decision)
            ?: return ApplyResult(Outcome.FAILED, "", false)
        return ApplyResult(Outcome.COPIED, copied, deleteOriginal = true)
    }

    /**
     * 사진을 폴더로 복사한다(공개 API — 'SD 카드로 옮기기'에서 쓴다).
     * 대상 폴더에 같은 이름·같은 크기의 파일이 이미 있으면 쓰지 않고 [CopyResult.skippedExisting] 로 돌려준다.
     * 실패하면 null.
     */
    fun copyPhoto(photo: PhotoInfo, folder: String): CopyResult? {
        val dir = ensureDir(folder) ?: return null
        val index = filesOf(dir)
        val base = TextUtil.sanitizeFileName(photo.name, "photo_${photo.id}.jpg")
        val decision = CopyDedupe.decide(base, photo.size, index.sizes)
        if (decision.skip) {
            val hit = index.files[decision.finalName]
            return CopyResult(hit?.uri ?: dir, decision.finalName, skippedExisting = true)
        }
        val name = writeCopy(photo, dir, index, decision) ?: return null
        return CopyResult(index.files[name]?.uri ?: dir, name, skippedExisting = false)
    }

    /**
     * 실제로 파일을 쓴다. 성공하면 폴더 안의 최종 파일 이름.
     * 이름이 같은 파일이 잘려 있던 경우([CopyDedupe.isPartialCopy]) 새 사본을 만든 뒤
     * 잘린 파일을 지우고 이름을 원래대로 되돌린다(이전 중단이 남긴 찌꺼기 정리).
     */
    private fun writeCopy(
        photo: PhotoInfo,
        dir: Uri,
        index: FolderIndex,
        decision: CopyDedupe.Decision
    ): String? {
        val base = TextUtil.sanitizeFileName(photo.name, "photo_${photo.id}.jpg")
        val partials = if (decision.willCopy) {
            variantsOf(base, index.sizes).filter { CopyDedupe.isPartialCopy(index.sizes[it] ?: 0L, photo.size) }
        } else emptyList()

        val mime = if (photo.mime.startsWith("image/")) photo.mime else "image/jpeg"
        val doc = try {
            DocumentsContract.createDocument(resolver, dir, mime, decision.finalName)
        } catch (e: Exception) {
            null
        } ?: return null
        try {
            val input = resolver.openInputStream(Uri.parse(photo.uriString)) ?: run {
                runCatching { DocumentsContract.deleteDocument(resolver, doc) }
                return null
            }
            input.use { ins ->
                resolver.openOutputStream(doc, "w")?.use { outs ->
                    ins.copyTo(outs, 64 * 1024)
                } ?: run {
                    runCatching { DocumentsContract.deleteDocument(resolver, doc) }
                    return null
                }
            }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, doc) }
            return null
        }
        index.put(decision.finalName, photo.size, doc)

        if (partials.isEmpty()) return decision.finalName

        // 완전한 사본을 만든 뒤에야 잘린 파일을 지운다(먼저 지우면 사진을 잃을 수 있다).
        var deleted = 0
        for (name in partials) {
            val child = index.files[name] ?: continue
            if (runCatching { DocumentsContract.deleteDocument(resolver, child.uri) }.getOrDefault(false)) {
                index.remove(name)
                deleted++
            }
        }
        if (deleted == 0 || index.files.containsKey(base)) return decision.finalName
        // 잘린 파일을 지웠으니 원래 이름으로 되돌린다(실패해도 `(2)` 이름으로 남을 뿐이다).
        val renamed = runCatching { DocumentsContract.renameDocument(resolver, doc, base) }.getOrNull()
        if (renamed != null) {
            index.remove(decision.finalName)
            index.put(base, photo.size, renamed)
            return base
        }
        return decision.finalName
    }

    /** 같은 뿌리 이름을 가진 파일들(예: `IMG_0001.jpg`, `IMG_0001 (2).jpg`). */
    private fun variantsOf(baseName: String, sizes: Map<String, Long>): List<String> {
        if (sizes.isEmpty()) return emptyList()
        val root = CopyDedupe.splitCopySuffix(baseName)?.first ?: baseName
        val out = ArrayList<String>()
        for (name in sizes.keys) {
            val r = CopyDedupe.splitCopySuffix(name)?.first ?: name
            if (r == root) out.add(name)
        }
        return out
    }

    /**
     * 이전 실행이 남긴 중복 사본을 정리한다(같은 폴더, 같은 뿌리 이름, 같은 크기일 때만).
     * @return 지운 파일 수
     */
    fun cleanupDuplicates(folder: String, baseNames: Collection<String>): Int {
        if (baseNames.isEmpty()) return 0
        val dir = ensureDir(folder) ?: return 0
        val index = filesOf(dir)
        val roots = baseNames.mapNotNull { CopyDedupe.splitCopySuffix(it)?.first ?: it }.toSet()
        val candidates = index.sizes.keys.filter { name ->
            val r = CopyDedupe.splitCopySuffix(name)?.first ?: name
            r in roots
        }
        val victims = CopyDedupe.duplicateVictims(candidates) { index.sizes[it] ?: 0L }
        var deleted = 0
        for (name in victims) {
            val child = index.files[name] ?: continue
            if (runCatching { DocumentsContract.deleteDocument(resolver, child.uri) }.getOrDefault(false)) {
                index.remove(name)
                deleted++
            }
        }
        return deleted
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
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE
                ),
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

    companion object {
        /** 색인 상한 — 비정상적으로 큰 폴더 구조에서 시간을 잡아먹지 않게. */
        private const val MAX_INDEX_FILES = 200_000
    }
}
