package moe.shizuku.manager

enum class Helps(private val url: String) {
    ADB("https://shizuku.rikka.app/guide/setup/"),
    RISH("https://shizuku.rikka.app/guide/rish/"),
    SUI("https://shizuku.rikka.app/guide/sui/");

    fun get(): String = url
}
