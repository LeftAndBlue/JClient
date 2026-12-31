package com.jmgo.jellylite.player.exo

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.jmgo.jellylite.player.video.PreloadedStreamHead

/**
 * 纯 JVM 可测的预热首部字节流拼接器：
 * 先 0ms 消费内存预热区 `[0, head.bytes.size)`，越界时按精确续读偏移惰性打开上游读取器。
 */
internal class PreloadedHeadStreamReader(
    private val head: PreloadedStreamHead,
    private val openUpstream: (position: Long, length: Long) -> Unit,
    private val readUpstream: (buffer: ByteArray, offset: Int, length: Int) -> Int
) {

    private var currentPosition: Long = 0L
    private var remainingRequested: Long = C.LENGTH_UNSET.toLong()
    var upstreamOpened: Boolean = false
        private set

    fun open(position: Long, requestedLength: Long): Long {
        currentPosition = position
        upstreamOpened = false
        remainingRequested = when {
            requestedLength != C.LENGTH_UNSET.toLong() -> requestedLength
            head.totalLength > 0L -> (head.totalLength - position).coerceAtLeast(0L)
            else -> C.LENGTH_UNSET.toLong()
        }
        return remainingRequested
    }

    fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remainingRequested == 0L) return C.RESULT_END_OF_INPUT

        if (currentPosition < head.bytes.size.toLong()) {
            val headRemaining = head.bytes.size.toLong() - currentPosition
            var toCopy = minOf(length.toLong(), headRemaining)
            if (remainingRequested != C.LENGTH_UNSET.toLong()) {
                toCopy = minOf(toCopy, remainingRequested)
            }
            val count = toCopy.toInt()
            if (count <= 0) return C.RESULT_END_OF_INPUT
            System.arraycopy(head.bytes, currentPosition.toInt(), buffer, offset, count)
            currentPosition += count
            if (remainingRequested != C.LENGTH_UNSET.toLong()) {
                remainingRequested -= count
            }
            return count
        }

        if (head.totalLength > 0L && currentPosition >= head.totalLength) {
            return C.RESULT_END_OF_INPUT
        }

        if (!upstreamOpened) {
            openUpstream(currentPosition, remainingRequested)
            upstreamOpened = true
        }

        val maxRead = if (remainingRequested != C.LENGTH_UNSET.toLong()) {
            minOf(length.toLong(), remainingRequested).toInt()
        } else {
            length
        }
        if (maxRead <= 0) return C.RESULT_END_OF_INPUT

        val read = readUpstream(buffer, offset, maxRead)
        if (read > 0) {
            currentPosition += read
            if (remainingRequested != C.LENGTH_UNSET.toLong()) {
                remainingRequested -= read
            }
        }
        return read
    }
}

/**
 * 预热头部直喂 DataSource（Media3 ExoPlayer 专用）：
 * - 当打开的直放 URL 命中 [PreloadedStreamHead] 且请求偏移位于已预热的首部区间 `[0, head.bytes.size)` 内时，
 *   直接从内存 0ms 返回字节流，消除首帧解析网络等待；
 * - 当读取越过预热前缀（或 Seek 到前缀之外）时，惰性无缝切换至上游 [OkHttpDataSource] 续读，对上层解复用器完全透明。
 */
@OptIn(markerClass = [UnstableApi::class])
class PreloadedHeadDataSource(
    private val upstream: DataSource,
    private val headProvider: (String) -> PreloadedStreamHead?
) : DataSource {

    private var activeSpec: DataSpec? = null
    private var reader: PreloadedHeadStreamReader? = null
    private var directUpstreamOpened: Boolean = false

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        activeSpec = dataSpec
        reader = null
        directUpstreamOpened = false

        val url = dataSpec.uri.toString()
        val head = if (dataSpec.httpMethod == DataSpec.HTTP_METHOD_GET) {
            headProvider(url)
        } else {
            null
        }

        if (head != null && dataSpec.position >= 0L && dataSpec.position < head.bytes.size.toLong()) {
            val r = PreloadedHeadStreamReader(
                head = head,
                openUpstream = { pos, len ->
                    val continuationSpec = dataSpec.buildUpon()
                        .setPosition(pos)
                        .setLength(len)
                        .build()
                    upstream.open(continuationSpec)
                },
                readUpstream = { buf, off, len -> upstream.read(buf, off, len) }
            )
            reader = r
            return r.open(dataSpec.position, dataSpec.length)
        }

        directUpstreamOpened = true
        return upstream.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val activeReader = reader
        return if (activeReader != null) {
            activeReader.read(buffer, offset, length)
        } else {
            upstream.read(buffer, offset, length)
        }
    }

    override fun getUri(): Uri? {
        val upstreamActive = directUpstreamOpened || (reader?.upstreamOpened == true)
        return if (upstreamActive) upstream.uri else activeSpec?.uri
    }

    override fun getResponseHeaders(): Map<String, List<String>> {
        val upstreamActive = directUpstreamOpened || (reader?.upstreamOpened == true)
        return if (upstreamActive) upstream.responseHeaders else emptyMap()
    }

    override fun close() {
        val shouldCloseUpstream = directUpstreamOpened || (reader?.upstreamOpened == true)
        activeSpec = null
        reader = null
        directUpstreamOpened = false
        if (shouldCloseUpstream) {
            upstream.close()
        }
    }

    class Factory(
        private val upstreamFactory: DataSource.Factory,
        private val headProvider: (String) -> PreloadedStreamHead?
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            PreloadedHeadDataSource(upstreamFactory.createDataSource(), headProvider)
    }
}
