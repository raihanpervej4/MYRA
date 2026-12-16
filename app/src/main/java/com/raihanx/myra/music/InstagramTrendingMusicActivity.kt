package com.raihanx.myra.music

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.raihanx.myra.JarvisApp
import com.raihanx.myra.databinding.ActivityInstagramTrendingMusicBinding
import com.raihanx.myra.databinding.ItemTrendingSongBinding
import com.raihanx.myra.util.ThemeManager
import kotlinx.coroutines.launch

/**
 * Instagram Trending Music Discovery screen with Verified Chart Trends & Grounded Viral Audio,
 * 30-second official audio previews, and Hindi / Bengali / English / Search support.
 *
 * Created by Raihan Sir.
 */
class InstagramTrendingMusicActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_INITIAL_QUERY = "initial_query"
        const val EXTRA_INITIAL_CATEGORY = "initial_category"
    }

    private lateinit var binding: ActivityInstagramTrendingMusicBinding
    private val manager by lazy { JarvisApp.instance.instagramTrendingMusicManager }

    private val adapter = SongsAdapter(
        onPreview = { song ->
            manager.togglePreview(song) { _, msg ->
                runOnUiThread {
                    binding.tvMusicStatusLine.text = msg
                }
            }
        },
        onOpenPlatform = { song ->
            val msg = manager.openOnInstagramOrMusicPlatform(song)
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityInstagramTrendingMusicBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ThemeManager.applyDynamicBackground(binding.root)

        binding.btnBackTrendingMusic.setOnClickListener { finish() }
        binding.rvTrendingSongs.layoutManager = LinearLayoutManager(this)
        binding.rvTrendingSongs.adapter = adapter

        binding.btnTabReelsViral.setOnClickListener { loadCategory(InstagramTrendingMusicManager.MusicCategory.REELS_VIRAL) }
        binding.btnTabHindi.setOnClickListener { loadCategory(InstagramTrendingMusicManager.MusicCategory.HINDI) }
        binding.btnTabBengali.setOnClickListener { loadCategory(InstagramTrendingMusicManager.MusicCategory.BENGALI) }
        binding.btnTabEnglish.setOnClickListener { loadCategory(InstagramTrendingMusicManager.MusicCategory.ENGLISH) }

        binding.btnMusicSearchGo.setOnClickListener { runSearch() }
        binding.etMusicSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                runSearch()
                true
            } else false
        }

        val initQuery = intent.getStringExtra(EXTRA_INITIAL_QUERY).orEmpty().trim()
        val initCat = intent.getStringExtra(EXTRA_INITIAL_CATEGORY).orEmpty()
        if (initQuery.isNotBlank()) {
            binding.etMusicSearch.setText(initQuery)
            runSearch()
        } else {
            val cat = runCatching { InstagramTrendingMusicManager.MusicCategory.valueOf(initCat) }
                .getOrDefault(InstagramTrendingMusicManager.MusicCategory.REELS_VIRAL)
            loadCategory(cat)
        }
    }

    private fun loadCategory(category: InstagramTrendingMusicManager.MusicCategory) {
        binding.tvMusicStatusLine.text = "Fetching ${category.label} from official music feeds..."
        lifecycleScope.launch {
            val items = manager.discoverByCategory(category)
            adapter.submitList(items)
            binding.tvMusicStatusLine.text = if (items.isEmpty()) {
                "No results loaded — check internet connection."
            } else {
                "Loaded ${items.size} tracks for ${category.label}."
            }
        }
    }

    private fun runSearch() {
        val q = binding.etMusicSearch.text?.toString()?.trim().orEmpty()
        if (q.isBlank()) return
        binding.tvMusicStatusLine.text = "Searching \"$q\"..."
        lifecycleScope.launch {
            val items = manager.searchSongs(q)
            adapter.submitList(items)
            binding.tvMusicStatusLine.text = if (items.isEmpty()) {
                "No verified catalog matches found for \"$q\"."
            } else {
                "Found ${items.size} match(es) for \"$q\"."
            }
        }
    }

    override fun onDestroy() {
        manager.stopPreview()
        super.onDestroy()
    }

    private class SongsAdapter(
        private val onPreview: (InstagramTrendingMusicManager.TrendingSongItem) -> Unit,
        private val onOpenPlatform: (InstagramTrendingMusicManager.TrendingSongItem) -> Unit
    ) : ListAdapter<InstagramTrendingMusicManager.TrendingSongItem, SongsAdapter.VH>(Diff) {

        object Diff : DiffUtil.ItemCallback<InstagramTrendingMusicManager.TrendingSongItem>() {
            override fun areItemsTheSame(
                a: InstagramTrendingMusicManager.TrendingSongItem,
                b: InstagramTrendingMusicManager.TrendingSongItem
            ) = a.title == b.title && a.artist == b.artist

            override fun areContentsTheSame(
                a: InstagramTrendingMusicManager.TrendingSongItem,
                b: InstagramTrendingMusicManager.TrendingSongItem
            ) = a == b
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemTrendingSongBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(b)
        }

        override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

        inner class VH(private val b: ItemTrendingSongBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(item: InstagramTrendingMusicManager.TrendingSongItem) {
                b.tvSongTitle.text = item.title
                b.tvSongArtist.text = "${item.artist} • ${item.categoryTag}"
                b.tvSongPopularity.text = item.popularityInfo
                b.tvSongSourceDate.text = "${item.sourceLabel} • ${item.discoveryDate}"
                b.btnPreviewSong.isEnabled = item.previewAudioUrl.isNotBlank()
                b.btnPreviewSong.text = if (item.previewAudioUrl.isNotBlank()) "Play Preview" else "No Preview"
                b.btnPreviewSong.setOnClickListener { onPreview(item) }
                b.btnOpenMusicPlatform.setOnClickListener { onOpenPlatform(item) }
            }
        }
    }
}
