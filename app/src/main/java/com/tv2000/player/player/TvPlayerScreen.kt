    fun normalizeXtreamHost(rawHost: String): String {
        val trimmed = rawHost.trim().removeSuffix("/")
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    fun loadXtream(cfg: XtreamConfig = XtreamConfig(xtreamHost, xtreamUser, xtreamPass)) {
        val cleanCfg = XtreamConfig(
            host = normalizeXtreamHost(cfg.host),
            username = cfg.username.trim(),
            password = cfg.password.trim()
        )
        if (cleanCfg.host.isBlank() || cleanCfg.username.isBlank() || cleanCfg.password.isBlank()) {
            statusMessage = "Xtream için Sunucu URL, Kullanıcı ve Şifre girin"
            return
        }
        xtreamHost = cleanCfg.host
        xtreamUser = cleanCfg.username
        xtreamPass = cleanCfg.password

        scope.launch {
            isLoading = true
            statusMessage = "Xtream sunucusuna bağlanılıyor..."
            TvStorage.saveSourceSettings(context, 1, m3uUrl, cleanCfg)
            try {
                val list = PlaylistParser.loadFromXtream(cleanCfg)
                applyLoadedItems(list)
            } catch (e: Exception) {
                statusMessage = "Xtream hatası: ${e.localizedMessage ?: e.message ?: "Bilinmeyen hata"}"
            } finally {
                isLoading = false
            }
        }
    }
