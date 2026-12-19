package com.mbox.app.adapters

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.mbox.app.R
import com.mbox.app.databinding.ItemBannerBinding
import com.mbox.app.databinding.ItemCategoryChipBinding
import com.mbox.app.databinding.ItemChannelCardBinding
import com.mbox.app.databinding.ItemContinueWatchingBinding
import com.mbox.app.databinding.ItemEpisodeButtonBinding
import com.mbox.app.databinding.ItemFeaturedCardBinding
import com.mbox.app.databinding.ItemRankedBinding
import com.mbox.app.databinding.ItemTrendingChipBinding
import com.mbox.app.databinding.ItemMoviePosterBinding
import com.mbox.app.databinding.ItemNoticeBinding
import com.mbox.app.databinding.ItemPlaylistBinding
import com.mbox.app.databinding.ItemPlaylistEntryBinding
import com.mbox.app.models.Banner
import com.mbox.app.models.Category
import com.mbox.app.models.Channel
import com.mbox.app.models.Movie
import com.mbox.app.models.Notice
import com.mbox.app.models.Playlist
import com.mbox.app.models.PlaylistItem
import com.mbox.app.models.WatchProgress
import com.mbox.app.utils.ImageUtils
import com.mbox.app.utils.TimeUtils

class BannerSliderAdapter(
    private val onClick: (Banner) -> Unit
) : RecyclerView.Adapter<BannerSliderAdapter.VH>() {

    private val items = mutableListOf<Banner>()

    fun submitList(list: List<Banner>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemBannerBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])
    override fun getItemCount(): Int = items.size

    inner class VH(private val binding: ItemBannerBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: Banner) {
            binding.tvBannerTitle.text = item.title
            binding.tvBannerSubtitle.text = item.subtitle
            binding.tvBannerBadge.text = item.actionType.ifBlank { "FEATURED" }
            ImageUtils.loadRemoteImage(binding.ivBannerImage, item.imageUrl)
            binding.root.setOnClickListener { onClick(item) }
        }
    }
}

class CategoryChipAdapter(
    private val onSelect: (Category) -> Unit
) : RecyclerView.Adapter<CategoryChipAdapter.VH>() {

    private val items = mutableListOf<Category>()
    private var selectedId: String = "all"

    fun submitList(list: List<Category>, selectedCategoryId: String) {
        items.clear()
        items.addAll(list)
        selectedId = selectedCategoryId
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemCategoryChipBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])
    override fun getItemCount(): Int = items.size

    inner class VH(private val binding: ItemCategoryChipBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: Category) {
            binding.chipCategory.text = item.name
            binding.chipCategory.isChecked = item.id == selectedId
            binding.chipCategory.setOnClickListener {
                selectedId = item.id
                notifyDataSetChanged()
                onSelect(item)
            }
        }
    }
}

class ChannelAdapter(
    private val matchParentWidth: Boolean = false,
    private val onClick: (Channel) -> Unit,
    private val onFavToggle: (Channel) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.VH>() {

    private val items = mutableListOf<Channel>()
    private var favIds: Set<String> = emptySet()

    fun submitList(list: List<Channel>, favoriteIds: Set<String>) {
        items.clear()
        items.addAll(list)
        favIds = favoriteIds
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemChannelCardBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        if (matchParentWidth) {
            binding.root.layoutParams = ViewGroup.MarginLayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                val m = (4 * parent.resources.displayMetrics.density).toInt()
                setMargins(m, m, m, m)
            }
        }
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])
    override fun getItemCount(): Int = items.size

    inner class VH(private val binding: ItemChannelCardBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: Channel) {
            binding.tvChannelName.text = item.name
            binding.tvChannelCategory.text = item.categoryName.ifBlank { "Live TV" }
            binding.tvNewBadge.visibility = View.VISIBLE
            ImageUtils.loadRemoteImage(binding.ivChannelLogo, item.logoUrl, R.drawable.ic_live_tv)
            val isFav = item.id in favIds
            binding.btnChannelFav.setImageResource(
                if (isFav) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border
            )
            binding.btnChannelFav.setOnClickListener { onFavToggle(item) }
            binding.root.setOnClickListener { onClick(item) }
        }
    }
}

class MoviePosterAdapter(
    private val matchParentWidth: Boolean = false,
    private val onClick: (Movie) -> Unit,
    private val onFavToggle: (Movie) -> Unit
) : RecyclerView.Adapter<MoviePosterAdapter.VH>() {

    private val items = mutableListOf<Movie>()
    private var favIds: Set<String> = emptySet()
    private var showNewBadge: Boolean = false

    fun submitList(list: List<Movie>, favoriteIds: Set<String>, showNew: Boolean = false) {
        items.clear()
        items.addAll(list)
        favIds = favoriteIds
        showNewBadge = showNew
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemMoviePosterBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        if (matchParentWidth) {
            binding.root.layoutParams = ViewGroup.MarginLayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                val m = (4 * parent.resources.displayMetrics.density).toInt()
                setMargins(m, m, m, m)
            }
        }
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])
    override fun getItemCount(): Int = items.size

    inner class VH(private val binding: ItemMoviePosterBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: Movie) {
            binding.tvMovieTitle.text = item.title
            binding.tvMovieGenre.text = listOf(
                item.genre.ifBlank { "Movie" },
                if (item.releaseYear > 0) item.releaseYear.toString() else ""
            ).filter { it.isNotBlank() }.joinToString(" • ")
            val language = item.language.ifBlank { item.audioLanguage }
                .ifBlank { item.audioTracks.keys.firstOrNull().orEmpty() }
            binding.tvMovieYearBadge.text = language.ifBlank {
                if (item.releaseYear > 0) item.releaseYear.toString() else "HD"
            }
            binding.tvNewBadge.visibility = if (showNewBadge) View.VISIBLE else View.GONE
            ImageUtils.loadRemoteImage(binding.ivMoviePoster, item.posterUrl.ifBlank { item.bannerUrl }, R.drawable.ic_movies)
            val isFav = item.id in favIds
            binding.btnMovieFav.setImageResource(
                if (isFav) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border
            )
            binding.btnMovieFav.setOnClickListener { onFavToggle(item) }
            binding.root.setOnClickListener { onClick(item) }
        }
    }
}

class ContinueWatchingAdapter(
    private val onClick: (WatchProgress) -> Unit
) : RecyclerView.Adapter<ContinueWatchingAdapter.VH>() {

    private val items = mutableListOf<WatchProgress>()

    fun submitList(list: List<WatchProgress>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemContinueWatchingBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])
    override fun getItemCount(): Int = items.size

    inner class VH(private val binding: ItemContinueWatchingBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: WatchProgress) {
            binding.tvCwTitle.text = item.title
            binding.progressCw.progress = item.progressPercent()
            binding.tvCwTime.text = "${TimeUtils.formatDurationMs(item.positionMs)} / ${TimeUtils.formatDurationMs(item.durationMs)}"
            binding.tvCwSubtitle.text = "Resume from ${TimeUtils.formatDurationMs(item.positionMs)}"
            ImageUtils.loadRemoteImage(binding.ivCwPoster, item.posterUrl, R.drawable.ic_movies)
            binding.root.setOnClickListener { onClick(item) }
        }
    }
}

class PlaylistAdapter(
    private val onClick: (Playlist) -> Unit,
    private val onDeleteLocal: (Playlist) -> Unit
) : RecyclerView.Adapter<PlaylistAdapter.VH>() {

    private val items = mutableListOf<Playlist>()

    fun submitList(list: List<Playlist>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemPlaylistBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])
    override fun getItemCount(): Int = items.size

    inner class VH(private val binding: ItemPlaylistBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: Playlist) {
            binding.tvPlaylistName.text = item.name
            val count = item.items.size
            val tag = if (item.isLocal) "Imported M3U" else "Saved Playlist"
            binding.tvPlaylistMeta.text = "$tag • $count items"
            ImageUtils.loadRemoteImage(binding.ivPlaylistThumb, item.imageUrl, R.drawable.ic_playlist)
            binding.btnDeleteLocalPlaylist.visibility = if (item.isLocal) View.VISIBLE else View.GONE
            binding.btnDeleteLocalPlaylist.setOnClickListener { onDeleteLocal(item) }
            binding.root.setOnClickListener { onClick(item) }
        }
    }
}

class PlaylistItemAdapter(
    private val onClick: (PlaylistItem) -> Unit
) : RecyclerView.Adapter<PlaylistItemAdapter.VH>() {

    private val items = mutableListOf<PlaylistItem>()
    private var activeId: String = ""

    fun submitList(list: List<PlaylistItem>, activeItemId: String = activeId) {
        items.clear()
        items.addAll(list)
        activeId = activeItemId
        notifyDataSetChanged()
    }

    fun setActiveId(activeItemId: String) {
        if (activeId == activeItemId) return
        activeId = activeItemId
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemPlaylistEntryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])
    override fun getItemCount(): Int = items.size

    inner class VH(private val binding: ItemPlaylistEntryBinding) : RecyclerView.ViewHolder(binding.root) {
        private var pulseAnim: ObjectAnimator? = null

        fun bind(item: PlaylistItem) {
            val ctx = binding.root.context
            val isPlaying = activeId.isNotBlank() && item.id == activeId
            val density = ctx.resources.displayMetrics.density

            binding.tvEntryTitle.text = item.title
            binding.tvEntryGroup.text = "${item.group} • ${item.type.uppercase()}"
            ImageUtils.loadRemoteImage(binding.ivEntryLogo, item.logoUrl, R.drawable.ic_live_tv)

            pulseAnim?.cancel()
            if (isPlaying) {
                binding.root.strokeColor = ContextCompat.getColor(ctx, R.color.mbox_red)
                binding.root.strokeWidth = (2 * density).toInt()
                binding.tvEntryTitle.setTextColor(ContextCompat.getColor(ctx, R.color.mbox_red))
                binding.tvPlayingBadge.visibility = View.VISIBLE
                pulseAnim = ObjectAnimator.ofFloat(binding.tvPlayingBadge, View.ALPHA, 1f, 0.35f, 1f).apply {
                    duration = 1100L
                    repeatCount = ValueAnimator.INFINITE
                    start()
                }
            } else {
                binding.root.strokeColor = ContextCompat.getColor(ctx, R.color.mbox_surface_stroke)
                binding.root.strokeWidth = (1 * density).toInt()
                binding.tvEntryTitle.setTextColor(ContextCompat.getColor(ctx, R.color.mbox_text_primary))
                binding.tvPlayingBadge.visibility = View.GONE
                binding.tvPlayingBadge.alpha = 1f
            }

            binding.root.setOnClickListener { onClick(item) }
        }
    }
}

class NoticeAdapter : RecyclerView.Adapter<NoticeAdapter.VH>() {

    private val items = mutableListOf<Notice>()

    fun submitList(list: List<Notice>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemNoticeBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])
    override fun getItemCount(): Int = items.size

    inner class VH(private val binding: ItemNoticeBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: Notice) {
            binding.tvNoticeTitle.text = item.title
            binding.tvNoticeDescription.text = item.description
            binding.tvNoticeDate.text = TimeUtils.formatDateTime(item.createdAt)
            binding.tvNoticeImportant.visibility = if (item.important) View.VISIBLE else View.GONE
            if (item.imageUrl.isNotBlank()) {
                binding.ivNoticeImage.visibility = View.VISIBLE
                ImageUtils.loadRemoteImage(binding.ivNoticeImage, item.imageUrl)
            } else {
                binding.ivNoticeImage.visibility = View.GONE
            }
        }
    }
}


data class FeaturedCardItem(
    val id: String,
    val title: String,
    val meta: String,
    val posterUrl: String,
    val type: String // movie | anime | channel
)

class FeaturedCardAdapter(
    private val onClick: (FeaturedCardItem) -> Unit,
    private val onBookmark: (FeaturedCardItem) -> Unit
) : RecyclerView.Adapter<FeaturedCardAdapter.VH>() {
    private val items = mutableListOf<FeaturedCardItem>()
    private var bookmarkedIds: Set<String> = emptySet()
    fun submitList(list: List<FeaturedCardItem>, bookmarked: Set<String> = emptySet()) {
        items.clear(); items.addAll(list); bookmarkedIds = bookmarked; notifyDataSetChanged()
    }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemFeaturedCardBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])
    override fun getItemCount(): Int = items.size
    inner class VH(private val binding: ItemFeaturedCardBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: FeaturedCardItem) {
            binding.tvFeaturedTitle.text = item.title
            binding.tvFeaturedMeta.text = item.meta
            ImageUtils.loadRemoteImage(binding.ivFeaturedPoster, item.posterUrl, R.drawable.ic_movies)
            binding.btnFeaturedBookmark.setImageResource(
                if (item.id in bookmarkedIds) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border
            )
            binding.btnFeaturedBookmark.setOnClickListener { onBookmark(item) }
            binding.btnFeaturedPlay.setOnClickListener { onClick(item) }
            binding.root.setOnClickListener { onClick(item) }
        }
    }
}

data class RankedItem(
    val id: String,
    val title: String,
    val meta: String,
    val posterUrl: String,
    val badge: String,
    val type: String // movie | anime | channel
)

class RankedAdapter(
    private val onDelete: ((RankedItem) -> Unit)? = null,
    private val onClick: (RankedItem) -> Unit
) : RecyclerView.Adapter<RankedAdapter.VH>() {
    private val items = mutableListOf<RankedItem>()
    fun submitList(list: List<RankedItem>) {
        items.clear(); items.addAll(list); notifyDataSetChanged()
    }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemRankedBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position], position + 1)
    override fun getItemCount(): Int = items.size
    inner class VH(private val binding: ItemRankedBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: RankedItem, rank: Int) {
            binding.tvRankedNumber.text = rank.toString()
            binding.tvRankedTitle.text = item.title
            binding.tvRankedMeta.text = item.meta
            binding.tvRankedBadge.text = item.badge
            binding.tvRankedBadge.visibility = if (item.badge.isBlank()) View.GONE else View.VISIBLE
            ImageUtils.loadRemoteImage(binding.ivRankedPoster, item.posterUrl, R.drawable.ic_movies)
            if (onDelete != null) {
                binding.btnRankedDelete.visibility = View.VISIBLE
                binding.ivRankedChevron.visibility = View.GONE
                binding.btnRankedDelete.setOnClickListener { onDelete.invoke(item) }
            } else {
                binding.btnRankedDelete.visibility = View.GONE
                binding.ivRankedChevron.visibility = View.VISIBLE
            }
            binding.root.setOnClickListener { onClick(item) }
        }
    }
}

class TrendingChipAdapter(
    private val onClick: (String) -> Unit
) : RecyclerView.Adapter<TrendingChipAdapter.VH>() {
    private val items = mutableListOf<String>()
    fun submitList(list: List<String>) {
        items.clear(); items.addAll(list); notifyDataSetChanged()
    }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemTrendingChipBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position], position + 1)
    override fun getItemCount(): Int = items.size
    inner class VH(private val binding: ItemTrendingChipBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(title: String, rank: Int) {
            binding.tvTrendNumber.text = rank.toString()
            binding.tvTrendTitle.text = title
            binding.root.setOnClickListener { onClick(title) }
        }
    }
}

class EpisodeButtonAdapter(
    private val onClick: (AnimeEpisodeRef) -> Unit
) : RecyclerView.Adapter<EpisodeButtonAdapter.VH>() {
    data class AnimeEpisodeRef(val id: String, val episodeNumber: Int)
    private val items = mutableListOf<AnimeEpisodeRef>()
    private var activeId: String = ""
    fun submitList(list: List<AnimeEpisodeRef>, activeEpisodeId: String = "") {
        items.clear(); items.addAll(list); activeId = activeEpisodeId; notifyDataSetChanged()
    }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemEpisodeButtonBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])
    override fun getItemCount(): Int = items.size
    inner class VH(private val binding: ItemEpisodeButtonBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: AnimeEpisodeRef) {
            val active = item.id == activeId
            binding.tvEpisodeNumber.text = String.format("%02d", item.episodeNumber)
            binding.tvEpisodeNumber.setBackgroundResource(
                if (active) R.drawable.bg_chip_selected else R.drawable.bg_card_dark
            )
            binding.tvEpisodeNumber.setTextColor(
                ContextCompat.getColor(binding.root.context, if (active) R.color.mbox_black else R.color.mbox_white)
            )
            binding.root.setOnClickListener { onClick(item) }
        }
    }
}
