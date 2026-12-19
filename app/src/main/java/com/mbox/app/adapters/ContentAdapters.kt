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
                val m = (6 * parent.resources.displayMetrics.density).toInt()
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
            binding.tvNewBadge.visibility = if (item.isNew) View.VISIBLE else View.GONE
            ImageUtils.loadRemoteImage(binding.ivChannelLogo, item.logoUrl, R.drawable.ic_live_tv)
            val isFav = item.id in favIds
            binding.btnChannelFav.setImageResource(
                if (isFav) R.drawable.ic_favorite else R.drawable.ic_favorite_border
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

    fun submitList(list: List<Movie>, favoriteIds: Set<String>) {
        items.clear()
        items.addAll(list)
        favIds = favoriteIds
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemMoviePosterBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        if (matchParentWidth) {
            binding.root.layoutParams = ViewGroup.MarginLayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                val m = (6 * parent.resources.displayMetrics.density).toInt()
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
            binding.tvMovieGenre.text = item.genre.ifBlank { "Movie" }
            binding.tvMovieYearBadge.text = if (item.releaseYear > 0) item.releaseYear.toString() else "HD"
            ImageUtils.loadRemoteImage(binding.ivMoviePoster, item.posterUrl.ifBlank { item.bannerUrl }, R.drawable.ic_movies)
            val isFav = item.id in favIds
            binding.btnMovieFav.setImageResource(
                if (isFav) R.drawable.ic_favorite else R.drawable.ic_favorite_border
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
            binding.tvCwSubtitle.text = "${TimeUtils.formatDurationMs(item.positionMs)} / ${TimeUtils.formatDurationMs(item.durationMs)}"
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
                binding.root.strokeColor = ContextCompat.getColor(ctx, R.color.mbox_cyan)
                binding.root.strokeWidth = (2 * density).toInt()
                binding.tvEntryTitle.setTextColor(ContextCompat.getColor(ctx, R.color.mbox_cyan))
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
