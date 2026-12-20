package io.github.ryanrrt.spw.emby.i18n;

import java.util.Locale;

/** 插件支持的三套独立界面语言：简体中文、台灣繁體中文、English。 */
public enum AppLang {
    ZH_CN("zh-CN"),
    ZH_TW("zh-TW"),
    EN("en");

    private final String tag;

    AppLang(String tag) {
        this.tag = tag;
    }

    public String tag() {
        return tag;
    }

    /**
     * 将 SPW 的 languageTag（空字符串代表跟随系统）映射为插件语言。
     * - 空字符串：按系统 Locale 解析（zh-Hant / TW / HK / MO → ZH_TW，其余 zh → ZH_CN，其他语言 → EN）
     * - zh-TW / zh-HK / zh-MO / zh-Hant* → ZH_TW
     * - zh / zh-CN / zh-SG / zh-Hans* → ZH_CN
     * - 其余非空语言标签（en / ja / ko / es 等）→ EN
     */
    public static AppLang fromTag(String tag, Locale fallback) {
        if (tag == null || tag.isBlank()) {
            Locale loc = fallback == null ? Locale.getDefault() : fallback;
            String lang = loc.getLanguage().toLowerCase(Locale.ROOT);
            if ("zh".equals(lang)) {
                String script = loc.getScript();
                String country = loc.getCountry();
                if ("Hant".equalsIgnoreCase(script)
                        || "TW".equalsIgnoreCase(country)
                        || "HK".equalsIgnoreCase(country)
                        || "MO".equalsIgnoreCase(country)) {
                    return ZH_TW;
                }
                return ZH_CN;
            }
            return EN;
        }
        String norm = tag.trim().replace('_', '-').toLowerCase(Locale.ROOT);
        if (norm.equals("zh") || norm.startsWith("zh-")) {
            if (norm.contains("-tw")
                    || norm.contains("-hk")
                    || norm.contains("-mo")
                    || norm.contains("-hant")) {
                return ZH_TW;
            }
            return ZH_CN;
        }
        return EN;
    }
}
