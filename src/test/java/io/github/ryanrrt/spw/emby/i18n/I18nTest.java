package io.github.ryanrrt.spw.emby.i18n;

import java.lang.reflect.Field;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 三语词库完整性、格式占位符一致性、SPW 语言标签映射与台灣繁體中文在地化（禁用中国用语）校验。
 */
public final class I18nTest {
    private static final Pattern PLACEHOLDER = Pattern.compile("%[sd]");

    /** 台灣繁體中文词库中严格禁止出现的简体或中国大陆惯用语。 */
    private static final List<String> BANNED_ZH_TW_TERMS =
            List.of(
                    "支持",
                    "程序",
                    "缓存",
                    "緩存",
                    "服务器",
                    "服務器",
                    "文件夹",
                    "文件夾",
                    "歌单",
                    "歌單",
                    "账号",
                    "賬號",
                    "账户",
                    "賬戶",
                    "登录",
                    "登錄",
                    "默认",
                    "默認",
                    "音频",
                    "音頻",
                    "网络",
                    "網絡",
                    "兼容",
                    "卸载",
                    "卸載",
                    "刷新",
                    "搜索",
                    "设备",
                    "設備",
                    "反馈",
                    "反饋",
                    "信息",
                    "质量",
                    "質量",
                    "视频",
                    "視頻",
                    "数据库",
                    "數據庫",
                    "智能",
                    "拉取",
                    "写回",
                    "寫回",
                    "红心",
                    "紅心",
                    "头图",
                    "頭圖",
                    "反代",
                    "局域网",
                    "局域網",
                    "配置",
                    "创建",
                    "創建",
                    "获取",
                    "獲取",
                    "加载",
                    "加載",
                    "导入",
                    "導入",
                    "凭据",
                    "憑據",
                    "令牌",
                    "后台",
                    "後台",
                    "双击",
                    "雙擊",
                    "曲库",
                    "曲庫",
                    "收起",
                    "播放栏",
                    "播放欄",
                    "列表",
                    "一键",
                    "一鍵",
                    "入库",
                    "入庫");

    public static void main(String[] args) throws Exception {
        testLanguageTagMapping();
        testAllStringsNonBlankAndPlaceholdersMatch();
        testTaiwanLocalizationRules();
        testFormatBytes();
        System.out.println("PASS I18nTest (AppLang mapping, tri-lingual completeness, ZH_TW localization)");
    }

    private static void testLanguageTagMapping() {
        Locale zhCnLoc = Locale.forLanguageTag("zh-CN");
        Locale zhTwLoc = Locale.forLanguageTag("zh-TW");
        Locale enUsLoc = Locale.forLanguageTag("en-US");

        check(AppLang.fromTag("", zhCnLoc) == AppLang.ZH_CN, "Blank tag follows zh-CN system locale");
        check(AppLang.fromTag("", zhTwLoc) == AppLang.ZH_TW, "Blank tag follows zh-TW system locale");
        check(AppLang.fromTag("", enUsLoc) == AppLang.EN, "Blank tag follows en-US system locale");
        check(AppLang.fromTag("zh", enUsLoc) == AppLang.ZH_CN, "zh tag maps to ZH_CN");
        check(AppLang.fromTag("zh-CN", enUsLoc) == AppLang.ZH_CN, "zh-CN tag maps to ZH_CN");
        check(AppLang.fromTag("zh-TW", zhCnLoc) == AppLang.ZH_TW, "zh-TW tag maps to ZH_TW");
        check(AppLang.fromTag("zh-HK", zhCnLoc) == AppLang.ZH_TW, "zh-HK tag maps to ZH_TW");
        check(AppLang.fromTag("zh-Hant", zhCnLoc) == AppLang.ZH_TW, "zh-Hant tag maps to ZH_TW");
        check(AppLang.fromTag("en", zhCnLoc) == AppLang.EN, "en tag maps to EN");
        check(AppLang.fromTag("ja", zhCnLoc) == AppLang.EN, "ja tag falls back to EN");
        check(AppLang.fromTag("ko", zhTwLoc) == AppLang.EN, "ko tag falls back to EN");
    }

    private static void testAllStringsNonBlankAndPlaceholdersMatch() throws Exception {
        I18n.Strings cn = I18n.of(AppLang.ZH_CN);
        I18n.Strings tw = I18n.of(AppLang.ZH_TW);
        I18n.Strings en = I18n.of(AppLang.EN);

        int checkedFields = 0;
        for (Field f : I18n.Strings.class.getFields()) {
            if (f.getType() != String.class) continue;
            checkedFields++;
            String vCn = (String) f.get(cn);
            String vTw = (String) f.get(tw);
            String vEn = (String) f.get(en);
            check(vCn != null && !vCn.isBlank(), "ZH_CN blank field: " + f.getName());
            check(vTw != null && !vTw.isBlank(), "ZH_TW blank field: " + f.getName());
            check(vEn != null && !vEn.isBlank(), "EN blank field: " + f.getName());

            List<String> pCn = placeholders(vCn);
            List<String> pTw = placeholders(vTw);
            List<String> pEn = placeholders(vEn);
            check(
                    pCn.equals(pTw) && pCn.equals(pEn),
                    "Placeholder mismatch for "
                            + f.getName()
                            + ": cn="
                            + pCn
                            + " tw="
                            + pTw
                            + " en="
                            + pEn);
        }
        check(checkedFields >= 120, "Expected full string bundle, got " + checkedFields);
    }

    private static void testTaiwanLocalizationRules() throws Exception {
        I18n.Strings tw = I18n.of(AppLang.ZH_TW);
        for (Field f : I18n.Strings.class.getFields()) {
            if (f.getType() != String.class) continue;
            String value = (String) f.get(tw);
            for (String banned : BANNED_ZH_TW_TERMS) {
                check(
                        !value.contains(banned),
                        "ZH_TW field '"
                                + f.getName()
                                + "' contains Mainland/banned term '"
                                + banned
                                + "': "
                                + value);
            }
            // 不允许在中文句中混用半形逗號或半形括號（排除 URL 範例）
            String stripped = value.replaceAll("https?://\\S+", "");
            check(
                    !stripped.contains(",") && !stripped.contains("(") && !stripped.contains(")"),
                    "ZH_TW field '" + f.getName() + "' contains half-width punctuation: " + value);
        }
    }

    private static void testFormatBytes() {
        check(I18n.formatBytes(0).equals("0 B"), "0 B");
        check(I18n.formatBytes(2048).equals("2.0 KB"), "2.0 KB");
        check(I18n.formatBytes(512L * 1024 * 1024).equals("512.0 MB"), "512.0 MB");
    }

    private static List<String> placeholders(String s) {
        List<String> list = new ArrayList<>();
        Matcher m = PLACEHOLDER.matcher(s);
        while (m.find()) list.add(m.group());
        return list;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError("FAILED: " + message);
    }
}
