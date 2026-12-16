package com.raihanx.myra.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.raihanx.myra.R
import com.raihanx.myra.data.model.ChatTurn
import com.raihanx.myra.databinding.ItemNairaChatMessageBinding
import com.raihanx.myra.intelligence.shopping.ShoppingIntelligenceEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

class JarvisChatAdapter(
    private val onEditUserMessage: ((String) -> Unit)? = null,
    private val onApproveBuildPlan: ((ChatTurn) -> Unit)? = null,
    private val onCancelBuildPlan: ((ChatTurn) -> Unit)? = null,
    private val onApkDownload: ((ChatTurn) -> Unit)? = null,
    private val onApkInstall: ((ChatTurn) -> Unit)? = null,
    private val onApkShare: ((ChatTurn) -> Unit)? = null,
    private val onApkOpenLocation: ((ChatTurn) -> Unit)? = null,
    private val onApkBuildAgain: ((ChatTurn) -> Unit)? = null
) : ListAdapter<ChatTurn, JarvisChatAdapter.MessageViewHolder>(DiffCallback) {

    companion object DiffCallback : DiffUtil.ItemCallback<ChatTurn>() {
        override fun areItemsTheSame(oldItem: ChatTurn, newItem: ChatTurn): Boolean = oldItem.id == newItem.id
        override fun areContentsTheSame(oldItem: ChatTurn, newItem: ChatTurn): Boolean = oldItem == newItem

        private val gson = Gson()
        private val imgClient = OkHttpClient()
        private val thumbCache = LruCache<String, Bitmap>(24)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MessageViewHolder {
        val binding = ItemNairaChatMessageBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return MessageViewHolder(binding)
    }

    override fun onBindViewHolder(holder: MessageViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class MessageViewHolder(
        private val binding: ItemNairaChatMessageBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(turn: ChatTurn) {
            val context = binding.root.context

            // User Bubble
            if (turn.userTranscript.isNotBlank()) {
                binding.layoutUserContainer.visibility = View.VISIBLE
                binding.tvUserMessage.text = turn.userTranscript

                binding.btnUserCopy.setOnClickListener {
                    copyToClipboard(context, "User message", turn.userTranscript)
                }

                binding.btnUserEdit.setOnClickListener {
                    onEditUserMessage?.invoke(turn.userTranscript)
                }
            } else {
                binding.layoutUserContainer.visibility = View.GONE
            }

            // Assistant Bubble
            if (turn.jarvisResponse.isNotBlank()) {
                binding.layoutAssistantContainer.visibility = View.VISIBLE
                binding.tvAssistantMessage.text = turn.jarvisResponse

                binding.btnAssistantCopy.setOnClickListener {
                    copyToClipboard(context, "MYRA response", turn.jarvisResponse)
                }

                binding.btnAssistantPlay.setOnClickListener {
                    Toast.makeText(context, "Playing response...", Toast.LENGTH_SHORT).show()
                }
            } else {
                binding.layoutAssistantContainer.visibility = View.GONE
            }

            // Build Plan Approval Controls
            if (turn.actionType == "TERMUX_BUILD_PLAN") {
                binding.layoutBuildPlanActions.visibility = View.VISIBLE
                binding.btnApproveBuild.setOnClickListener { onApproveBuildPlan?.invoke(turn) }
                binding.btnCancelBuildPlan.setOnClickListener { onCancelBuildPlan?.invoke(turn) }
            } else {
                binding.layoutBuildPlanActions.visibility = View.GONE
            }

            // APK Attachment Controls
            if (turn.actionType == "TERMUX_APK_READY" && !turn.apkPath.isNullOrBlank()) {
                binding.layoutApkAttachmentCard.visibility = View.VISIBLE
                binding.tvApkCardTitle.text = turn.apkFileName ?: "generated-app.apk"
                binding.tvApkCardMeta.text = listOfNotNull(
                    turn.apkPackageName,
                    turn.apkBuildVariant,
                    turn.apkSizeLabel
                ).joinToString(" • ")

                binding.btnApkDownload.setOnClickListener { onApkDownload?.invoke(turn) }
                binding.btnApkInstall.setOnClickListener { onApkInstall?.invoke(turn) }
                binding.btnApkShare.setOnClickListener { onApkShare?.invoke(turn) }
                binding.btnApkOpenLocation.setOnClickListener { onApkOpenLocation?.invoke(turn) }
                binding.btnApkBuildAgain.setOnClickListener { onApkBuildAgain?.invoke(turn) }
            } else {
                binding.layoutApkAttachmentCard.visibility = View.GONE
            }

            // Inline Smart Shopping Products Carousel
            val shopJson = turn.shoppingProductsJson
            if (!shopJson.isNullOrBlank()) {
                val listType = object : TypeToken<List<ShoppingIntelligenceEngine.ShoppingProduct>>() {}.type
                val products: List<ShoppingIntelligenceEngine.ShoppingProduct> = runCatching {
                    gson.fromJson<List<ShoppingIntelligenceEngine.ShoppingProduct>>(shopJson, listType)
                }.getOrDefault(emptyList())

                if (products.isNotEmpty()) {
                    binding.scrollShoppingProducts.visibility = View.VISIBLE
                    binding.layoutShoppingProductsContainer.removeAllViews()
                    products.forEach { prod ->
                        val card = buildShoppingProductCard(context, prod)
                        binding.layoutShoppingProductsContainer.addView(card)
                    }
                } else {
                    binding.scrollShoppingProducts.visibility = View.GONE
                }
            } else {
                binding.scrollShoppingProducts.visibility = View.GONE
            }
        }

        private fun buildShoppingProductCard(
            context: Context,
            product: ShoppingIntelligenceEngine.ShoppingProduct
        ): View {
            val density = context.resources.displayMetrics.density
            val cardWidth = (224 * density).toInt()
            val pad = (10 * density).toInt()
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_jarvis_chat_assistant)
                setPadding(pad, pad, pad, pad)
                val lp = LinearLayout.LayoutParams(cardWidth, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.marginEnd = (10 * density).toInt()
                layoutParams = lp
            }

            if (product.imageUrl.startsWith("https://")) {
                val iv = ImageView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (115 * density).toInt()
                    ).apply { bottomMargin = (6 * density).toInt() }
                    scaleType = ImageView.ScaleType.CENTER_CROP
                }
                loadThumbnailInto(product.imageUrl, iv)
                card.addView(iv)
            }

            val badge = TextView(context).apply {
                text = listOf(product.platform, product.verdictBadge).filter { it.isNotBlank() }.joinToString(" • ")
                textSize = 11f
                setTextColor(0xFFE91E78.toInt())
                setTypeface(null, android.graphics.Typeface.BOLD)
            }
            val title = TextView(context).apply {
                text = product.title
                textSize = 13f
                maxLines = 2
                setTypeface(null, android.graphics.Typeface.BOLD)
            }
            val priceRating = TextView(context).apply {
                text = "${product.price}  |  ${product.rating}"
                textSize = 12f
                setPadding(0, (4 * density).toInt(), 0, (4 * density).toInt())
            }
            val details = TextView(context).apply {
                text = listOf(product.specsSummary, product.reviewSummary, product.sellerReputation)
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
                textSize = 11f
                maxLines = 4
            }
            val btnOpen = MaterialButton(context).apply {
                text = "Open on ${product.platform}"
                isAllCaps = false
                textSize = 11f
                setOnClickListener {
                    runCatching {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(product.productUrl)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }.onFailure {
                        Toast.makeText(context, "Unable to open shopping link.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            card.addView(badge)
            card.addView(title)
            card.addView(priceRating)
            card.addView(details)
            card.addView(btnOpen)
            return card
        }

        private fun loadThumbnailInto(url: String, imageView: ImageView) {
            thumbCache.get(url)?.let {
                imageView.setImageBitmap(it)
                return
            }
            imageView.tag = url
            CoroutineScope(Dispatchers.IO).launch {
                val bmp = runCatching {
                    val req = Request.Builder().url(url).build()
                    imgClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) null
                        else resp.body?.byteStream()?.use { BitmapFactory.decodeStream(it) }
                    }
                }.getOrNull()
                if (bmp != null) {
                    thumbCache.put(url, bmp)
                    withContext(Dispatchers.Main) {
                        if (imageView.tag == url) {
                            imageView.setImageBitmap(bmp)
                        }
                    }
                }
            }
        }

        private fun copyToClipboard(context: Context, label: String, text: String) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText(label, text)
            clipboard.setPrimaryClip(clip)
            Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
        }
    }
}
