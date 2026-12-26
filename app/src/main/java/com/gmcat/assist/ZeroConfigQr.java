package com.gmcat.assist;

import java.util.HashMap;
import java.util.Map;

/**
 * 解析光猫「零配置二维码」的内容（key=value&key=value 形式）。
 *
 * <p>已确认的三家样本字段名统一，都含 ssid1 / wifipwd / username / userpwd /
 * sn / ip / vendor / productname / date，部分带 mac / cmei / lanability：
 *
 * <pre>
 * 华为 V175:      ssid1=CMCC-e6CH&wifipwd=ec4g4575&username=user&userpwd=cg#k7k3d
 *                  &model=FTTR-Wi-Fi6&sn=HWTC45D8F7B9&ip=192.168.1.1&vendor=HUAWEI
 *                  &productname=V175&date=202605&lanability=GE,GE,GE,GE
 *                  &mac=D04E99A67DEB&cmei=111122546880590
 * 烽火 HG6145D1:  ssid1=CMCC-Jx2T-5G-FAST&wifipwd=2wuue7jg&username=user&userpwd=mf3dsy5m
 *                  &model=model2&sn=FHTT4E2B8360&ip=192.168.1.1&vendor=FH
 *                  &productname=HG6145D1&date=202206
 * 终端公司 H3-1s: ssid1=CMCC-ena5&wifipwd=7x262t7x&username=user&userpwd=jdrca
 *                  &model=model1&sn=CMDCA465841A&ip=192.168.1.1&vendor=CMDC
 *                  &productname=H3-1s&date=202210
 * </pre>
 *
 * <p>注意：内容里可能有 '#'（如 userpwd=cg#k7k3d）、','（lanability=GE,GE,GE,GE），
 * 所以必须按 '&' 切分、再按第一个 '=' 切，不能当 URL 参数去解析。
 */
public final class ZeroConfigQr {

    private final Map<String, String> map = new HashMap<>();

    private ZeroConfigQr() {
    }

    /**
     * 尝试把扫码文本解析为零配置参数。
     *
     * @return 解析成功返回对象；不像零配置二维码时返回 null（调用方退回拍照识别）
     */
    public static ZeroConfigQr parse(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty() || !s.contains("=")) {
            return null;
        }
        // 去掉可能存在的 ac:/前面怪字符，或包裹引号
        s = s.replace("\"", "");
        if (s.startsWith("{")) {
            // JSON 形式没见过，先不处理
            return null;
        }

        // 有的写法以分号结尾（专利 CN118200768A：...&date=xxx;），
        // 不处理的话分号会被带进最后一个字段的 value 里
        if (s.endsWith(";")) {
            s = s.substring(0, s.length() - 1).trim();
        }

        ZeroConfigQr q = new ZeroConfigQr();
        for (String kv : s.split("&")) {
            int eq = kv.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String k = kv.substring(0, eq).trim().toLowerCase();
            String v = kv.substring(eq + 1).trim();
            if (k.isEmpty() || v.isEmpty()) {
                continue;
            }
            q.map.put(k, v);
        }

        // 至少要有 ssid 或 sn 之一，才认为是零配置码，避免把随便一段含等号
        // 的二维码（比如网址带 ?a=b）误判
        boolean looksLikeZero = q.map.containsKey("ssid1")
                || q.map.containsKey("wifipwd")
                || q.map.containsKey("userpwd")
                || (q.map.containsKey("sn") && q.map.containsKey("vendor"));
        if (!looksLikeZero) {
            return null;
        }
        if (q.ssid().isEmpty() && q.sn().isEmpty()) {
            return null;
        }
        return q;
    }

    public String get(String key) {
        String v = map.get(key.toLowerCase());
        return v == null ? "" : v;
    }

    /** 2.4G 无线名（也常是唯一的名字，5G 名需另推）。 */
    public String ssid() {
        String v = get("ssid1");
        if (v.isEmpty()) {
            v = get("ssid");
        }
        return v;
    }

    /** 无线密码，两频段共用。 */
    public String wifiPwd() {
        String v = get("wifipwd");
        if (v.isEmpty()) {
            v = get("wifipwd5g");
        }
        if (v.isEmpty()) {
            v = get("wifi_pwd");
        }
        return v;
    }

    public String adminUser() {
        String v = get("username");
        if (v.isEmpty()) {
            v = get("user");
        }
        if (v.isEmpty()) {
            v = get("adminuser");
        }
        return v;
    }

    public String adminPwd() {
        String v = get("userpwd");
        if (v.isEmpty()) {
            v = get("password");
        }
        if (v.isEmpty()) {
            v = get("adminpwd");
        }
        return v;
    }

    public String sn() {
        return get("sn");
    }

    public String ip() {
        String v = get("ip");
        if (v.isEmpty()) {
            v = get("gw");
        }
        return v;
    }

    public String vendor() {
        return get("vendor");
    }

    public String productName() {
        String v = get("productname");
        if (v.isEmpty()) {
            v = get("product");
        }
        return v;
    }

    public String model() {
        return get("model");
    }

    /**
     * 产品名称码（productname 字段）的人话解释。
     *
     * <p>中国移动《智慧家庭智能组网产品技术规范》1.4.2 节定义了 2 位数字的名称码：
     * 01=Wi-Fi 5 路由器、11/30~31=Wi-Fi 6 路由器、32~33=Wi-Fi 7 路由器、
     * 50=Wi-Fi 6 光网关、60=Wi-Fi 6 光路由 等。光网关/光路由的 productname
     * 有时不是数字而是厂商自定义型号（如 HN8546X6N-30），原样返回。
     */
    public static String productNameCodeLabel(String code) {
        if (code == null) {
            return "";
        }
        switch (code.trim()) {
            case "01":
                return "Wi-Fi 5 路由器";
            case "11":
            case "30":
            case "31":
                return "Wi-Fi 6 路由器";
            case "32":
            case "33":
                return "Wi-Fi 7 路由器";
            case "04":
                return "Wi-Fi 5 电力猫";
            case "14":
                return "Wi-Fi 6 电力猫";
            case "08":
                return "Wi-Fi 5 AP 面板";
            case "13":
                return "Wi-Fi 6 AP 面板";
            case "34":
                return "Wi-Fi 7 AP 面板";
            case "12":
                return "PoE 交换机";
            case "16":
            case "50":
                return "Wi-Fi 6 光网关";
            case "52":
            case "53":
                return "Wi-Fi 7 光网关";
            case "55":
                return "无频光网关";
            case "60":
                return "Wi-Fi 6 光路由";
            case "62":
            case "63":
                return "Wi-Fi 7 光路由";
            default:
                return "";
        }
    }

    public String mac() {
        return get("mac");
    }

    public String cmei() {
        return get("cmei");
    }

    public String date() {
        return get("date");
    }

    public String lanability() {
        return get("lanability");
    }

    /** WiFi 制式，如 WiFi6。部分新机型（HN8546X6N、F7615MV3）带这个字段。 */
    public String wifiType() {
        return get("wifitype");
    }

    /** 是否解析出了「至少一组可用的无线名 + 密码」。 */
    public boolean usable() {
        return !ssid().isEmpty() && !wifiPwd().isEmpty();
    }

    /**
     * 转成和 AI 拍照识别一致的结果结构，这样后面的界面、连接流程完全复用。
     *
     * <p>关于 5G：二维码里只有 ssid1（2.4G 的名字），但 5G 名字有规律——
     * 华为 / 中兴 / 贝尔等基本都是「2.4G 名 + -5G」，密码和 2.4G 相同。
     * 所以这里按这个规律推出 5G 名称和密码，让 5G 卡片也显示出来；
     * 用户可以在卡片里直接改。
     */
    public VisionClient.Result toResult() {
        VisionClient.Result r = new VisionClient.Result();
        r.ssid24g = ssid();
        r.pwd24g = wifiPwd();

        // 5G 名 = 2.4G 名 + -5G，密码两频段共用。各家命名基本一致。
        if (!r.ssid24g.isEmpty()) {
            r.ssid5g = r.ssid24g + "-5G";
            r.pwd5g = r.pwd24g;
            r.hasSeparate5g = true;
        } else {
            r.ssid5g = "";
            r.pwd5g = "";
            r.hasSeparate5g = false;
        }

        r.adminUrl = ip();
        r.adminUser = adminUser();
        r.adminPassword = adminPwd();
        r.sn = sn();
        r.mac = mac();
        r.model = model().isEmpty() ? productName() : model();

        StringBuilder extra = new StringBuilder();
        String pn = productName();
        String pnLabel = productNameCodeLabel(pn);
        if (pnLabel.isEmpty()) {
            appendExtra(extra, "产品名", pn);
        } else {
            // 产品名称码是数字（如 01），翻成人话再显示，原始编码也留一份
            appendExtra(extra, "产品类型", pnLabel + "（" + pn + "）");
        }
        appendExtra(extra, "厂商", vendor());
        appendExtra(extra, "生产日期", date());
        appendExtra(extra, "CMEI", cmei());
        appendExtra(extra, "WiFi", wifiType());
        appendExtra(extra, "LAN口", lanability());
        r.extra = extra.toString();

        r.confidence = "high";
        r.note = "来自零配置二维码";
        return r;
    }

    private static void appendExtra(StringBuilder sb, String label, String value) {
        if (value == null || value.isEmpty()) {
            return;
        }
        if (sb.length() > 0) {
            sb.append('；');
        }
        sb.append(label).append(": ").append(value);
    }
}
