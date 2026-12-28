package com.watube.yard.api

import android.os.SystemClock
import android.util.Base64
import android.util.LruCache
import com.watube.yard.api.obj.Channel
import com.watube.yard.api.obj.ChannelTab
import com.watube.yard.api.obj.ChannelTabResponse
import com.watube.yard.api.obj.ChapterSegment
import com.watube.yard.api.obj.Comment
import com.watube.yard.api.obj.CommentsPage
import com.watube.yard.api.obj.ContentItem
import com.watube.yard.api.obj.DeArrowContent
import com.watube.yard.api.obj.MetaInfo
import com.watube.yard.api.obj.PipedStream
import com.watube.yard.api.obj.Playlist
import com.watube.yard.api.obj.PreviewFrames
import com.watube.yard.api.obj.SearchResult
import com.watube.yard.api.obj.SegmentData
import com.watube.yard.api.obj.StreamItem
import com.watube.yard.api.obj.StreamItem.Companion.TYPE_CHANNEL
import com.watube.yard.api.obj.StreamItem.Companion.TYPE_PLAYLIST
import com.watube.yard.api.obj.StreamItem.Companion.TYPE_STREAM
import com.watube.yard.api.obj.Streams
import com.watube.yard.api.obj.Subtitle
import com.watube.yard.extensions.sha256Sum
import com.watube.yard.extensions.toID
import com.watube.yard.helpers.NewPipeExtractorInstance
import com.watube.yard.helpers.PlayerHelper
import com.watube.yard.ui.dialogs.ShareDialog.Companion.YOUTUBE_FRONTEND_URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.services.youtube.YoutubeStreamHelper
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.ContentAvailability
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import retrofit2.HttpException
import java.util.concurrent.TimeUnit
import kotlin.time.toKotlinInstant

// region Local Extraction
private fun VideoStream.toPipedStream() = PipedStream(
    url = content,
    codec = codec,
    format = format?.toString(),
    height = height,
    width = width,
    quality = getResolution(),
    mimeType = format?.mimeType,
    bitrate = bitrate,
    initStart = initStart,
    initEnd = initEnd,
    indexStart = indexStart,
    indexEnd = indexEnd,
    fps = fps,
    durationMs = itagItem?.approxDurationMs,
    contentLength = itagItem?.contentLength ?: 0L,
    itag = itagItem?.id,
    lastModified = itagItem?.lastModified,
    xtags = itagItem?.xtags
)

private fun AudioStream.toPipedStream() = PipedStream(
    url = content,
    format = format?.toString(),
    quality = "$averageBitrate bits",
    bitrate = bitrate,
    mimeType = format?.mimeType,
    initStart = initStart,
    initEnd = initEnd,
    indexStart = indexStart,
    indexEnd = indexEnd,
    durationMs = itagItem?.approxDurationMs,
    contentLength = itagItem?.contentLength ?: 0L,
    codec = codec,
    audioTrackId = audioTrackId,
    audioTrackName = audioTrackName,
    audioTrackLocale = audioLocale?.toLanguageTag(),
    audioTrackType = audioTrackType?.name,
    videoOnly = false,
    itag = itagItem?.id,
    lastModified = itagItem?.lastModified,
    isDrc = itagItem?.isDrc,
    xtags = itagItem?.xtags
)

fun StreamInfoItem.toStreamItem(
    uploaderAvatarUrl: String? = null,
    feedInfo: StreamInfoItem? = null,
): StreamItem {
    val uploadDate = uploadDate ?: feedInfo?.uploadDate
    val textualUploadDate = textualUploadDate ?: feedInfo?.textualUploadDate

    return StreamItem(
        type = TYPE_STREAM,
        url = url.toID(),
        // if available prefer the RSS feed title, since it's untranslated
        title = feedInfo?.name ?: name,
        uploaded = uploadDate?.offsetDateTime()?.toEpochSecond()?.times(1000) ?: -1,
        uploadedDate = textualUploadDate ?: uploadDate?.offsetDateTime()?.toLocalDateTime()
            ?.toLocalDate()
            ?.toString(),
        uploaderName = uploaderName,
        uploaderUrl = uploaderUrl?.toID(),
        uploaderAvatar = uploaderAvatarUrl ?: uploaderAvatars.maxByOrNull { it.height }?.url,
        thumbnail = thumbnails.maxByOrNull { it.height }?.url,
        duration = duration,
        views = viewCount,
        uploaderVerified = isUploaderVerified,
        shortDescription = shortDescription,
        isShort = isShortFormContent
    )
}

fun InfoItem.toContentItem() = when (this) {
    is StreamInfoItem -> if (contentAvailability in arrayOf(
            ContentAvailability.AVAILABLE,
            ContentAvailability.UPCOMING,
            ContentAvailability.UNKNOWN
        )
    ) ContentItem(
        url = url.toID(),
        type = TYPE_STREAM,
        thumbnail = thumbnails.maxByOrNull { it.height }?.url.orEmpty(),
        title = name,
        uploaderAvatar = uploaderAvatars.maxByOrNull { it.height }?.url.orEmpty(),
        uploaderUrl = uploaderUrl?.toID(),
        uploaderName = uploaderName,
        uploaded = uploadDate?.offsetDateTime()?.toInstant()?.toEpochMilli() ?: -1,
        isShort = isShortFormContent,
        views = viewCount,
        shortDescription = shortDescription,
        verified = isUploaderVerified,
        duration = duration
    ) else null

    is ChannelInfoItem -> ContentItem(
        url = url.toID(),
        name = name,
        type = TYPE_CHANNEL,
        thumbnail = thumbnails.maxByOrNull { it.height }?.url.orEmpty(),
        subscribers = subscriberCount,
        videos = streamCount
    )

    is PlaylistInfoItem -> ContentItem(
        url = url.toID(),
        type = TYPE_PLAYLIST,
        title = name,
        name = name,
        shortDescription = description.content,
        thumbnail = thumbnails.maxByOrNull { it.height }?.url.orEmpty(),
        videos = streamCount,
        uploaderVerified = isUploaderVerified,
        uploaderName = uploaderName,
        uploaderUrl = uploaderUrl?.toID()
    )

    else -> null
}

// the following classes are necessary because kotlinx can't deserialize
// classes from external libraries as they're not annotated
@Serializable
private data class NextPage(
    val url: String? = null,
    val id: String? = null,
    val ids: List<String>? = null,
    val cookies: Map<String, String>? = null,
    val body: String? = null
)

fun Page.toNextPageString() = JsonHelper.json.encodeToString(
    NextPage(url, id, ids, cookies, body?.let { Base64.encodeToString(it, Base64.DEFAULT) })
)

fun String.toPage(): Page = with(JsonHelper.json.decodeFromString<NextPage>(this)) {
    return Page(url, id, ids, cookies, body?.let { Base64.decode(it, Base64.DEFAULT) })
}

@Serializable
private data class TabData(
    val originalUrl: String? = null,
    val url: String? = null,
    val id: String? = null,
    val contentFilters: List<String>? = null,
    val sortFilter: String? = null,
)

fun ListLinkHandler.toTabDataString() = JsonHelper.json.encodeToString(
    TabData(originalUrl, url, id, contentFilters, sortFilter)
)

// A stored tab string is local data that may be old or damaged: refuse it cleanly instead of
// passing nulls to the extractor (its link handler fields are non-null).
fun String.toListLinkHandler() = with(JsonHelper.json.decodeFromString<TabData>(this)) {
    val tabUrl = requireNotNull(url) { "Stored channel tab has no URL" }
    ListLinkHandler(
        originalUrl ?: tabUrl,
        tabUrl,
        requireNotNull(id) { "Stored channel tab has no id" },
        contentFilters.orEmpty(),
        sortFilter.orEmpty()
    )
}
// endregion

// region Channels
fun ChannelInfo.toChannel() = Channel(
    id = id,
    name = name,
    description = description,
    verified = isVerified,
    avatarUrl = avatars.maxByOrNull { it.height }?.url,
    bannerUrl = banners.maxByOrNull { it.height }?.url,
    tabs = tabs.filterNot { it.contentFilters.contains(ChannelTabs.VIDEOS) }
        .map { ChannelTab(it.contentFilters.first().lowercase(), it.toTabDataString()) },
    subscriberCount = subscriberCount
)
// endregion

// region Playlists
fun PlaylistInfo.toPlaylist() = Playlist(
    name = name,
    description = description.content,
    thumbnailUrl = thumbnails.maxByOrNull { it.height }?.url,
    uploaderUrl = uploaderUrl.toID(),
    bannerUrl = banners.maxByOrNull { it.height }?.url,
    uploader = uploaderName,
    uploaderAvatar = uploaderAvatars.maxByOrNull { it.height }?.url,
    videos = streamCount.toInt(),
    relatedStreams = relatedItems.map { it.toStreamItem() },
    nextpage = nextPage?.toNextPageString()
)
// endregion

// region Comments
fun CommentsInfoItem.toComment() = Comment(
    author = uploaderName.orEmpty(),
    commentId = commentId.orEmpty(),
    commentText = commentText.content,
    commentedTime = textualUploadDate.orEmpty(),
    commentedTimeMillis = uploadDate?.offsetDateTime()?.toEpochSecond()?.times(1000),
    commentorUrl = uploaderUrl?.toID().orEmpty(),
    hearted = isHeartedByUploader,
    creatorReplied = hasCreatorReply(),
    likeCount = likeCount.toLong(),
    pinned = isPinned,
    verified = isUploaderVerified,
    replyCount = replyCount.toLong(),
    repliesPage = replies?.toNextPageString(),
    thumbnail = thumbnails.maxByOrNull { it.height }?.url.orEmpty(),
    channelOwner = isChannelOwner
)
// endregion

class NewPipeMediaServiceRepository : MediaServiceRepository {
    // region Trends
    // see https://github.com/TeamNewPipe/NewPipeExtractor/tree/dev/extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/extractors/kiosk
    private val trendingCategories = TrendingCategory.entries.associate {
        when (it) {
            TrendingCategory.GAMING -> it to "trending_gaming"
            TrendingCategory.TRAILERS -> it to "trending_movies_and_shows"
            TrendingCategory.PODCASTS -> it to "trending_podcasts_episodes"
            TrendingCategory.MUSIC -> it to "trending_music"
            TrendingCategory.LIVE -> it to "live"
        }
    }

    override fun getTrendingCategories(): List<TrendingCategory> =
        trendingCategories.keys.toList()

    override suspend fun getTrending(region: String, category: TrendingCategory): List<StreamItem> {
        val kioskList = NewPipeExtractorInstance.extractor.kioskList
        kioskList.forceContentCountry(ContentCountry(region))

        val kioskId = requireNotNull(trendingCategories[category]) { "Unknown trending category" }
        val extractor = kioskList.getExtractorById(kioskId, null)
        extractor.fetchPage()

        val info = KioskInfo.getInfo(extractor)
        return info.relatedItems.filterIsInstance<StreamInfoItem>().map { it.toStreamItem() }
    }
    // endregion

    // region Local Extraction
    override suspend fun getStreams(videoId: String): Streams = extractStreams(videoId, withDislikes = true)

    /**
     * Without the dislike count: a download has no use for it, and Return YouTube Dislike would
     * be told the video id for nothing while the download sheet waits on its answer.
     */
    override suspend fun getStreamsForDownload(videoId: String): Streams =
        extractStreams(videoId, withDislikes = false)

    private suspend fun extractStreams(videoId: String, withDislikes: Boolean): Streams = withContext(Dispatchers.IO) {
        val respAsync = async {
            StreamInfo.getInfo("$YOUTUBE_FRONTEND_URL/watch?v=$videoId")
        }
        val dislikesAsync = async {
            if (withDislikes && PlayerHelper.localRYD) runCatching {
                RetrofitInstance.externalApi.getVotes(videoId).dislikes
            }.getOrElse { -1 } else -1
        }
        val (resp, dislikes) = Pair(respAsync.await(), dislikesAsync.await())

        Streams(
            title = resp.name,
            description = resp.description.content,
            uploader = resp.uploaderName,
            uploaderAvatar = resp.uploaderAvatars.maxByOrNull { it.height }?.url,
            uploaderUrl = resp.uploaderUrl.toID(),
            uploaderVerified = resp.isUploaderVerified,
            uploaderSubscriberCount = resp.uploaderSubscriberCount,
            category = resp.category,
            views = resp.viewCount,
            likes = resp.likeCount,
            dislikes = dislikes,
            license = resp.licence,
            hls = resp.hlsUrl,
            dash = resp.dashMpdUrl,
            tags = resp.tags,
            metaInfo = resp.metaInfo.map {
                MetaInfo(
                    it.title,
                    it.content.content,
                    it.urls.map { url -> url.toString() },
                    it.urlTexts
                )
            },
            // Privacy can be missing from the response: keep the model default ("public")
            visibility = resp.privacy?.name?.lowercase() ?: "public",
            // Watube 27A1 fix: the livestream flag was never reliably mapped from NewPipe,
            // so live videos could be treated as VODs -> DASH/HLS selection went down the
            // wrong branch and playback failed with a source error.
            // Note: `resp` here is an org.schabi.newpipe.extractor.stream.StreamInfo, which
            // exposes getStreamType() but has NO `livestream` property (that one only exists
            // on StreamInfoItem) -> derive liveness from the stream type enum instead.
            livestream = resp.streamType in LIVE_STREAM_TYPES ||
                // fallback for extractors that leave the duration unset/zero for live content
                (resp.duration <= 0 && resp.streamType !in NON_LIVE_TYPES),
            duration = resp.duration,
            // No upload date (e.g. some live streams): leave both unset instead of crashing
            uploadTimestamp = resp.uploadDate?.offsetDateTime()?.toInstant()?.toKotlinInstant(),
            uploaded = resp.uploadDate?.offsetDateTime()?.toEpochSecond()?.times(1000),
            thumbnailUrl = resp.thumbnails.maxByOrNull { it.height }?.url.orEmpty(),
            relatedStreams = resp.relatedItems
                .filterIsInstance<StreamInfoItem>()
                .map { item -> item.toStreamItem() },
            chapters = resp.streamSegments.map {
                ChapterSegment(
                    title = it.title.orEmpty(),
                    image = it.previewUrl.orEmpty(),
                    start = it.startTimeSeconds.toLong()
                )
            },
            audioStreams = resp.audioStreams.map { it.toPipedStream() },
            videoStreams = resp.videoOnlyStreams.map { it.toPipedStream().copy(videoOnly = true) },
            //+ resp.videoStreams.map { it.toPipedStream().copy(videoOnly = false) },
            previewFrames = resp.previewFrames.map {
                PreviewFrames(
                    it.urls,
                    it.frameWidth,
                    it.frameHeight,
                    it.totalCount,
                    it.durationPerFrame.toLong(),
                    it.framesPerPageX,
                    it.framesPerPageY
                )
            },
            subtitles = resp.subtitles.map {
                Subtitle(
                    it.content,
                    it.format?.mimeType,
                    // YouTube's own track label tells same-language tracks apart (CC1, DTVCC1...)
                    it.name?.takeIf { name -> name.isNotBlank() } ?: it.displayLanguageName,
                    it.languageTag,
                    it.isAutoGenerated
                )
            },
            // currently, isShortFormContent always seems to return false
            isShort = resp.isShortFormContent || (resp.videoStreams + resp.videoOnlyStreams)
                .firstOrNull()?.let { it.height > it.width } ?: false,
            serverAbrStreamingUrl = resp.serverAbrStreamingUrl,
            videoPlaybackUstreamerConfig = resp.ustreamerConfig,
        )
    }
    // endregion

    // region SABR Streaming
    /**
     * Two requests to YouTube only: a fresh visitor id, then the visionOS player the stream comes
     * from. A full extraction also loaded the watch page data again and asked Return YouTube
     * Dislike and DeArrow once more, for nothing new. The new session shares no identifier with
     * the previous one, and no token or script of Google's runs on the device.
     */
    override suspend fun renewStreamingSession(videoId: String, streams: Streams): Streams? =
        withContext(Dispatchers.IO) {
            val cpn = YoutubeParsingHelper.generateContentPlaybackNonce()
            val response = YoutubeStreamHelper.getVisionOsPlayerResponse(
                NewPipe.getPreferredContentCountry(), NewPipe.getPreferredLocalization(), videoId, cpn
            )
            // same fields as the extractor's getServerAbrStreamingUrl() / getUstreamerConfig()
            val url = response.getObject("streamingData").getString("serverAbrStreamingUrl")
            val config = response.getObject("playerConfig").getObject("mediaCommonConfig")
                .getObject("mediaUstreamerRequestConfig").getString("videoPlaybackUstreamerConfig")
            if (url == null || config == null) return@withContext null
            streams.copy(serverAbrStreamingUrl = "$url&cpn=$cpn", videoPlaybackUstreamerConfig = config)
        }
    // endregion

    // region SponsorBlock
    override suspend fun getSegments(
        videoId: String, category: List<String>, actionType: List<String>?
    ): SegmentData {
        // use hashed video id for privacy
        // https://wiki.sponsor.ajay.app/w/API_Docs#GET_/api/skipSegments/:sha256HashPrefix
        val prefix = videoId.sha256Sum().substring(0, 4)
        val key = "$prefix|${category.sorted()}|${actionType.orEmpty().sorted()}"
        val now = SystemClock.elapsedRealtime()

        // the answer covers every video under the prefix: reopening a video (or the player
        // asking again after a rotation) needs no new request while it is fresh
        val prefixSegments = segmentCache.get(key)
            ?.takeIf { (fetchedAt, _) -> now - fetchedAt < SEGMENT_CACHE_TTL_MS }
            ?.second
            ?: fetchPrefixSegments(prefix, category, actionType)
                .also { segmentCache.put(key, now to it) }

        // no segment for this video: an empty answer, not an error (the usual case)
        return prefixSegments.firstOrNull { it.videoID == videoId } ?: SegmentData(videoID = videoId)
    }

    /** A 404 is the API's "no segment under this prefix", the answer for most videos. */
    private suspend fun fetchPrefixSegments(
        prefix: String, category: List<String>, actionType: List<String>?
    ): List<SegmentData> = try {
        RetrofitInstance.externalApi.getSegments(prefix, category, actionType)
    } catch (e: HttpException) {
        if (e.code() == HTTP_NOT_FOUND) emptyList() else throw e
    }
    // endregion

    // region DeArrow
    override suspend fun getDeArrowContent(videoId: String): DeArrowContent? =
        runCatching {
            RetrofitInstance.externalApi.getDeArrowContent(
                // use hashed video id for privacy
                // https://wiki.sponsor.ajay.app/w/API_Docs/DeArrow#GET_/api/branding/:sha256HashPrefix
                videoId.sha256Sum().substring(0, 4)
            )
        }.getOrDefault(emptyMap())[videoId]?.let { value ->
            value.copy(
                thumbnails = value.thumbnails.map { thumbnail ->
                    thumbnail.takeIf { it.original } ?: thumbnail.copy(
                        thumbnail = "${DEARROW_THUMBNAIL_URL}?videoID=$videoId&time=${thumbnail.timestamp}"
                    )
                })
        }
    // endregion

    // region Search
    override suspend fun getSearchResults(searchQuery: String, filter: String): SearchResult {
        val queryHandler = NewPipeExtractorInstance.extractor.searchQHFactory.fromQuery(
            searchQuery,
            listOf(filter),
            ""
        )
        val searchInfo = SearchInfo.getInfo(NewPipeExtractorInstance.extractor, queryHandler)

        return SearchResult(
            items = searchInfo.relatedItems.mapNotNull { it.toContentItem() },
            nextpage = searchInfo.nextPage?.toNextPageString(),
            suggestion = searchInfo.searchSuggestion,
            corrected = searchInfo.isCorrectedSearch
        )
    }

    override suspend fun getSearchResultsNextPage(
        searchQuery: String,
        filter: String,
        nextPage: String
    ): SearchResult {
        val queryHandler = NewPipeExtractorInstance.extractor.searchQHFactory.fromQuery(
            searchQuery,
            listOf(filter),
            ""
        )
        val searchInfo = SearchInfo.getMoreItems(
            NewPipeExtractorInstance.extractor,
            queryHandler,
            nextPage.toPage()
        )
        return SearchResult(
            items = searchInfo.items.mapNotNull { it.toContentItem() },
            nextpage = searchInfo.nextPage?.toNextPageString()
        )
    }

    override suspend fun getSuggestions(query: String): List<String> {
        return NewPipeExtractorInstance.extractor.suggestionExtractor.suggestionList(query)
    }
    // endregion

    // region Channels
    private suspend fun getLatestVideos(channelInfo: ChannelInfo): Pair<List<StreamItem>, String?> {
        val relatedTab = channelInfo.tabs.find { it.contentFilters.contains(ChannelTabs.VIDEOS) }
            ?: return emptyList<StreamItem>() to null

        val relatedStreamsResp = getChannelTab(relatedTab.toTabDataString())
        return relatedStreamsResp.content.map { it.toStreamItem() } to relatedStreamsResp.nextpage
    }

    override suspend fun getChannel(channelId: String): Channel {
        val channelUrl = "$YOUTUBE_FRONTEND_URL/channel/${channelId}"
        val channelInfo = ChannelInfo.getInfo(NewPipeExtractorInstance.extractor, channelUrl)

        val channel = channelInfo.toChannel()

        val relatedVideos = getLatestVideos(channelInfo)
        channel.relatedStreams = relatedVideos.first
        channel.nextpage = relatedVideos.second

        return channel
    }

    override suspend fun getChannelTab(data: String, nextPage: String?): ChannelTabResponse {
        val linkListHandler = data.toListLinkHandler()

        val (items, newNextPage) = if (nextPage == null) {
            val resp = ChannelTabInfo.getInfo(NewPipeExtractorInstance.extractor, linkListHandler)
            resp.relatedItems to resp.nextPage
        } else {
            val resp = ChannelTabInfo.getMoreItems(
                NewPipeExtractorInstance.extractor,
                linkListHandler,
                nextPage.toPage()
            )
            resp.items to resp.nextPage
        }

        return ChannelTabResponse(
            content = items.mapNotNull { it.toContentItem() },
            nextpage = newNextPage?.toNextPageString()
        )
    }

    override suspend fun getChannelByName(channelName: String): Channel {
        // a handle (@name) has its own address, the extractor reads it as is
        val channelUrl = if (channelName.startsWith("@")) "$YOUTUBE_FRONTEND_URL/$channelName"
        else "$YOUTUBE_FRONTEND_URL/c/$channelName"
        val channelInfo = ChannelInfo.getInfo(NewPipeExtractorInstance.extractor, channelUrl)

        val channel = channelInfo.toChannel()

        val relatedVideos = getLatestVideos(channelInfo)
        channel.relatedStreams = relatedVideos.first
        channel.nextpage = relatedVideos.second

        return channel
    }

    override suspend fun getChannelNextPage(channelId: String, nextPage: String): Channel {
        val url = "${YOUTUBE_FRONTEND_URL}/channel/${channelId}/videos"
        val listLinkHandler = ListLinkHandler(url, url, channelId, listOf("videos"), "")
        val tab = getChannelTab(listLinkHandler.toTabDataString(), nextPage)
        return Channel(
            relatedStreams = tab.content.map { it.toStreamItem() },
            nextpage = tab.nextpage
        )
    }
    // endregion

    // region Playlists
    override suspend fun getPlaylist(playlistId: String): Playlist {
        val playlistUrl = "${YOUTUBE_FRONTEND_URL}/playlist?list=${playlistId}"
        val playlistInfo = PlaylistInfo.getInfo(playlistUrl)

        return playlistInfo.toPlaylist()
    }

    override suspend fun getPlaylistNextPage(playlistId: String, nextPage: String): Playlist {
        val playlistUrl = "${YOUTUBE_FRONTEND_URL}/playlist?list=${playlistId}"
        val playlistInfo = PlaylistInfo.getMoreItems(
            NewPipeExtractorInstance.extractor,
            playlistUrl,
            nextPage.toPage()
        )

        return Playlist(
            relatedStreams = playlistInfo.items.map { it.toStreamItem() },
            nextpage = playlistInfo.nextPage?.toNextPageString()
        )
    }
    // endregion

    // region Comments
    override suspend fun getComments(videoId: String): CommentsPage {
        val url = "${YOUTUBE_FRONTEND_URL}/watch?v=$videoId"
        // YouTube always has a comments extractor; null only for services without comments
        val commentsInfo = CommentsInfo.getInfo(url)
            ?: return CommentsPage(disabled = true)

        return CommentsPage(
            nextpage = commentsInfo.nextPage?.toNextPageString(),
            disabled = commentsInfo.isCommentsDisabled,
            commentCount = commentsInfo.commentsCount.toLong(),
            comments = commentsInfo.relatedItems.map { it.toComment() },
            liveChat = commentsInfo.isLiveChat
        )
    }

    override suspend fun getCommentsNextPage(videoId: String, nextPage: String): CommentsPage {
        val url = "${YOUTUBE_FRONTEND_URL}/watch?v=$videoId"
        val commentsInfo = CommentsInfo.getMoreItems(
            NewPipeExtractorInstance.extractor,
            url,
            nextPage.toPage()
        )

        return CommentsPage(
            nextpage = commentsInfo.nextPage?.toNextPageString(),
            comments = commentsInfo.items.map { it.toComment() }
        )
    }
    // endregion

    companion object {
        // region Local Extraction
        // Watube 27A1: exhaustive set of "currently live" stream types exposed by the
        // NewPipe extractor (the fork pinned here has no LIVE_PREMIERE constant; a premiere
        // is reported as POST_LIVE_STREAM until it starts, then as LIVE_STREAM).
        private val LIVE_STREAM_TYPES = setOf(
            StreamType.LIVE_STREAM,
            StreamType.AUDIO_LIVE_STREAM,
            StreamType.POST_LIVE_STREAM,
            StreamType.POST_LIVE_AUDIO_STREAM,
        )

        // Types that are definitely NOT live -> excluded from the zero-duration fallback.
        private val NON_LIVE_TYPES = setOf(
            StreamType.VIDEO_STREAM,
            StreamType.AUDIO_STREAM,
        )
        // endregion

        // region SponsorBlock
        private const val SEGMENT_CACHE_ENTRIES = 64
        private val SEGMENT_CACHE_TTL_MS = TimeUnit.MINUTES.toMillis(30)
        private const val HTTP_NOT_FOUND = 404

        /** prefix answers by "prefix|categories|action types", with their fetch time */
        private val segmentCache = LruCache<String, Pair<Long, List<SegmentData>>>(
            SEGMENT_CACHE_ENTRIES
        )

        /** after a submission or a vote: the next read must show the new state */
        fun invalidateSegmentCache() = segmentCache.evictAll()
        // endregion

        // region DeArrow
        private const val DEARROW_THUMBNAIL_URL =
            "https://dearrow-thumb.ajay.app/api/v1/getThumbnail"
        // endregion
    }
}
