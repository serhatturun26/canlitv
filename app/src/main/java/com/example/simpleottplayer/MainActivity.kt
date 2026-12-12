import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

private fun loadM3uFromUrl(m3uUrl: String) {
    CoroutineScope(Dispatchers.IO).launch {
        try {
            val rawText = URL(m3uUrl).readText()
            val parsedChannels = M3uParser.parse(rawText)

            withContext(Dispatchers.Main) {
                channels.clear()
                channels.addAll(parsedChannels)
                binding.rvChannels.adapter?.notifyDataSetChanged()
                channels.firstOrNull()?.let { playChannel(it) }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
