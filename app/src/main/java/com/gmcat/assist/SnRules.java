package com.gmcat.assist;

import java.util.regex.Pattern;

/**
 * 判断扫到的条码文本属于哪类编号。
 *
 * <p>机顶盒标签上常并排印四个条码：STB ID、SN、MAC、遥控器 SN。扫码器会把它们
 * **全部**解出来，而用户只要 STB ID。所以不能取第一个，必须按格式挑。
 *
 * <p>运营商定制盒的 STB ID 是 32 位十六进制（规范见运营商机顶盒技术规范），
 * 标签上常在前面多印一个 0，实际是 33 位、以 0033 开头。
 */
public final class SnRules {

    /** 33 位或 32 位，以 00 或 10 开头（运营商编号段），纯十六进制。 */
    private static final Pattern STB_ID = Pattern.compile("^(00|10)[0-9A-Fa-f]{30,31}$");

    /** 33 位、0033 开头，最严格的形态。 */
    private static final Pattern STB_ID_STRICT = Pattern.compile("^0033[0-9A-Fa-f]{29}$");

    /**
     * 光猫 / FTTR 的 SN 前缀对照（厂商 ID）。
     *
     * <p>标签上印的是 4 个字母的厂商代码：HWTC=华为，ZTEG=中兴，FHTT=烽火，
     * YHTC=友华，NEBL=贝尔，ALCL=阿尔卡特/贝尔系，SKYW=创维，CMDC=中移物联，
     * CIOT=中智物联。
     *
     * <p>同一厂商的 8 位十六进制写法（如华为 48575443）只在系统内部用，
     * 实际标签上见不到，所以不认那种形式。
     */
    private static final Pattern ONT_SN = Pattern.compile(
            "^(HWTC|ZTEG|FHTT|YHTC|NEBL|ALCL|SKYW|CMDC|CIOT|CMCC|CMHI|EC8E|FHT|HGU)"
                    + "[0-9A-Za-z]{5,24}$");

    private static final Pattern MAC = Pattern.compile(
            "^[0-9A-Fa-f]{2}([:-][0-9A-Fa-f]{2}){5}$");

    /** 不带分隔符的 12 位十六进制。ZTE 等光猫标签上 MAC 条码就是这种裸写法。 */
    private static final Pattern BARE_MAC = Pattern.compile("^[0-9A-Fa-f]{12}$");

    private static final Pattern URL = Pattern.compile("(?i)^(https?://|www\\.).*");

    private SnRules() {
    }

    /** 判定结果。 */
    public enum Kind {
        /** 明确是 STB ID。 */
        STB_ID,
        /** 明确是光猫 SN（HWTC / 48575443）。 */
        ONT_SN,
        /** 看起来是 MAC。 */
        MAC,
        /** 遥控器 SN 之类，明确要丢弃。 */
        REMOTE,
        /** 认不出来，格式不匹配任何规则。 */
        UNKNOWN,
    }

    public static Kind classify(String raw) {
        if (raw == null) {
            return Kind.UNKNOWN;
        }
        // 有些条码印刷时带空格或连字符，先去掉再判断
        String v = raw.trim().replaceAll("[\\s\\-]", "");
        if (v.isEmpty()) {
            return Kind.UNKNOWN;
        }

        if (STB_ID_STRICT.matcher(v).matches() || STB_ID.matcher(v).matches()) {
            return Kind.STB_ID;
        }
        if (MAC.matcher(raw.trim()).matches()) {
            return Kind.MAC;
        }
        if (ONT_SN.matcher(v).matches()) {
            return Kind.ONT_SN;
        }
        // 遥控器 SN：标签上以 99 开头的 15~20 位纯数字
        if (v.matches("^99\\d{13,18}$")) {
            return Kind.REMOTE;
        }
        return Kind.UNKNOWN;
    }

    /** 是否值得自动录入（明确属于可识别类型）。 */
    public static boolean isUsable(Kind k) {
        return k == Kind.STB_ID || k == Kind.ONT_SN;
    }

    /**
     * 当前选中的类型是否需要用 STB ID 严格筛选。
     *
     * <p>只有机顶盒类的标签会并排印多个条码（STB ID / SN / MAC / 遥控器 SN），
     * 才需要挑。光猫、FTTR、摄像头等设备的码直接收即可，
     * 套用 STB ID 规则反而会把正确内容判成「不是 STB ID」而拒收。
     */
    public static boolean needsStbFilter(String groupName) {
        if (groupName == null) {
            return false;
        }
        String n = groupName.replace(" ", "");
        return n.contains("机顶盒") || n.contains("IPTV") || n.contains("OTT");
    }

    /**
     * 当前选中的类型是否属于「光猫 / FTTR」——只录 SN（HWTC / 48575443 开头）。
     *
     * <p>这些设备的标签上也可能有 MAC、WiFi 名等并排的码，同样要按格式挑，
     * 只是目标不是 STB ID 而是光猫 SN。
     */
    public static boolean needsOntSnFilter(String groupName) {
        if (groupName == null) {
            return false;
        }
        String n = groupName.replace(" ", "");
        return n.contains("光猫") || n.contains("FTTR") || n.contains("光猫");
    }

    /**
     * 从一批候选里挑光猫 SN（HWTC / 48575443 开头）。
     * 找不到返回 null。
     */
    public static String pickOntSn(String[] candidates) {
        if (candidates == null) {
            return null;
        }
        for (String c : candidates) {
            if (c == null || c.trim().isEmpty()) {
                continue;
            }
            if (classify(c) == Kind.ONT_SN) {
                return c.trim();
            }
        }
        return null;
    }

    /**
     * 兜底：没有命中任何已知厂商前缀时，挑一个「最像 SN」的候选。
     *
     * <p>厂商前缀表是有限的，新厂商 / 贴牌机的前缀可能不在表里。
     * 这时候宁可收下来并打上「未确认」标记，也不该一声不吭地丢掉 ——
     * 用户至少能在列表里看见，自己判断对不对。
     *
     * <p>排除：MAC（带冒号/连字符或裸 12 位十六进制）、STB ID（33 位十六进制）、
     * 网址、纯数字的遥控器码、带点号的其他编号。
     */
    public static String pickUnknownLikeSn(String[] candidates) {
        if (candidates == null) {
            return null;
        }
        for (String c : candidates) {
            if (c == null) {
                continue;
            }
            String raw = c.trim();
            String v = raw.replaceAll("[\\s\\-]", "");
            if (v.isEmpty()) {
                continue;
            }
            // 排除明显不是 SN 的：MAC（含裸 12 位十六进制）、STB ID、网址
            if (MAC.matcher(raw).matches() || BARE_MAC.matcher(v).matches()) {
                continue;
            }
            if (URL.matcher(raw).matches()) {
                continue;
            }
            if (STB_ID.matcher(v).matches() || STB_ID_STRICT.matcher(v).matches()) {
                continue;
            }
            if (v.matches("^99\\d{13,18}$")) {
                continue;
            }
            // 带点号、空格、斜杠这类的多半是别的编号（如点分格式的 SN），不要
            if (raw.matches(".*[./\\\\:@].*")) {
                continue;
            }
            boolean alphaNum = v.matches(".*[A-Za-z].*") && v.matches(".*[0-9].*");
            if (alphaNum && v.length() >= 8 && v.length() <= 32) {
                return raw;
            }
        }
        return null;
    }

    /**
     * 从一批候选里挑最该采用的那一个（机顶盒类专用）。
     *
     * <p>规则：STB ID 优先，其次光猫 SN；MAC 和遥控器 SN 一律不采用。
     * 全都认不出来时返回 null，由调用方提示用户。
     */
    public static String pickBest(String[] candidates) {
        if (candidates == null || candidates.length == 0) {
            return null;
        }
        String bestStb = null;
        String bestOnt = null;
        for (String c : candidates) {
            if (c == null || c.trim().isEmpty()) {
                continue;
            }
            Kind k = classify(c);
            if (k == Kind.STB_ID && bestStb == null) {
                bestStb = c.trim();
            } else if (k == Kind.ONT_SN && bestOnt == null) {
                bestOnt = c.trim();
            }
        }
        if (bestStb != null) {
            return bestStb;
        }
        return bestOnt;
    }

    /** 给用户看的类型名。 */
    public static String label(Kind k) {
        switch (k) {
            case STB_ID:
                return "STB ID";
            case ONT_SN:
                return "光猫 SN";
            case MAC:
                return "MAC 地址";
            case REMOTE:
                return "遥控器 SN";
            default:
                return "未知格式";
        }
    }
}
