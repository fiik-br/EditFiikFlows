package com.fiik.EditFlows.about

/** Informações fixas da tela Sobre. */
object AboutInfo {
    const val REPOSITORY_URL = "https://github.com/fiik-br/EditFiikFlows"
    const val ISSUES_URL = "https://github.com/fiik-br/EditFiikFlows/issues"
    const val LICENSE_URL = "https://www.gnu.org/licenses/gpl-3.0.html"

    fun versionLabel(versionName: String, versionCode: Int): String {
        return "$versionName ($versionCode)"
    }
}
