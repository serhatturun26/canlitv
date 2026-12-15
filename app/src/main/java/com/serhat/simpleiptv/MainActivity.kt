private fun syncAllListsOnStartup() {
    val prefs = getSharedPreferences("iptv", Context.MODE_PRIVATE)
    val mode = prefs.getString("mode", "") ?: ""
    if (mode.isEmpty() || isStartupSyncRunning) return

    isStartupSyncRunning = true
    Toast.makeText(this, "Listeler sunucudan çekiliyor...", Toast.LENGTH_SHORT).show()

    lifecycleScope.launch(Dispatchers.IO) {
        try {
            if (mode == "xtream") {
                val liveList = fetchCategoryFromServer("live", prefs)
                saveItemsToCache("live", liveList)

                val vodList = fetchCategoryFromServer("vod", prefs)
                saveItemsToCache("vod", vodList)

                val seriesList = fetchCategoryFromServer("series", prefs)
                saveItemsToCache("series", seriesList)

                withContext(Dispatchers.Main) {
                    isStartupSyncRunning = false
                    Toast.makeText(
                        this@MainActivity,
                        "Hazır -> Canlı: ${liveList.size}, Film: ${vodList.size}, Dizi: ${seriesList.size}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } else if (mode == "m3u") {
                val liveList = fetchCategoryFromServer("live", prefs)
                saveItemsToCache("live", liveList)

                withContext(Dispatchers.Main) {
                    isStartupSyncRunning = false
                    Toast.makeText(
                        this@MainActivity,
                        "M3U Hazır -> Kanal: ${liveList.size}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } else {
                withContext(Dispatchers.Main) {
                    isStartupSyncRunning = false
                }
            }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                isStartupSyncRunning = false
                Toast.makeText(
                    this@MainActivity,
                    "Liste çekme hatası: ${e.message ?: "Bilinmeyen hata"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}
