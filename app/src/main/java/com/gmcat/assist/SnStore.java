package com.gmcat.assist;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 扫码录 SN 里的一批记录，按设备类型分组。
 *
 * <p>会持久化到本地：现场扫到一半切出去打电话、或者 App 被系统杀掉，
 * 回来还能接着扫，不用从头再来。
 */
public class SnStore {

    private static final String PREF = "sn_scan";
    private static final String KEY = "groups";
    private static final String KEY_ACTIVE = "active_group";

    /** 一个设备类型 + 它下面的 SN 列表。 */
    public static class Group {
        public String name;
        public final List<String> items = new ArrayList<>();

        Group(String name) {
            this.name = name;
        }
    }

    /** 默认设备类型。用户可以自己加。 */
    private static final String[] DEFAULT_GROUPS = {
            "光猫", "FTTR 主", "FTTR 从", "IPTV 机顶盒", "OTT 机顶盒",
            "摄像头", "康养", "路由器",
    };

    private SnStore() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static List<String> defaultGroupNames() {
        List<String> out = new ArrayList<>();
        for (String s : DEFAULT_GROUPS) {
            out.add(s);
        }
        return out;
    }

    /** 读出全部分组。第一次使用时用默认类型初始化，但不预置空组。 */
    public static List<Group> load(Context c) {
        List<Group> groups = new ArrayList<>();
        String raw = sp(c).getString(KEY, null);
        if (raw == null) {
            return groups;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Group g = new Group(o.optString("name"));
                JSONArray items = o.optJSONArray("items");
                if (items != null) {
                    for (int j = 0; j < items.length(); j++) {
                        g.items.add(items.getString(j));
                    }
                }
                groups.add(g);
            }
        } catch (JSONException ignore) {
            // 数据坏了就当空，不要阻断使用
        }
        return groups;
    }

    public static void save(Context c, List<Group> groups) {
        JSONArray arr = new JSONArray();
        try {
            for (Group g : groups) {
                JSONObject o = new JSONObject();
                o.put("name", g.name);
                JSONArray items = new JSONArray();
                for (String s : g.items) {
                    items.put(s);
                }
                o.put("items", items);
                arr.put(o);
            }
        } catch (JSONException ignore) {
            return;
        }
        sp(c).edit().putString(KEY, arr.toString()).apply();
    }

    public static String activeGroup(Context c) {
        return sp(c).getString(KEY_ACTIVE, DEFAULT_GROUPS[0]);
    }

    public static void setActiveGroup(Context c, String name) {
        sp(c).edit().putString(KEY_ACTIVE, name).apply();
    }

    /** 找到指定名字的组，没有就建一个并追加到列表里。 */
    public static Group findOrCreate(List<Group> groups, String name) {
        for (Group g : groups) {
            if (g.name.equals(name)) {
                return g;
            }
        }
        Group g = new Group(name);
        groups.add(g);
        return g;
    }

    public static int totalCount(List<Group> groups) {
        int n = 0;
        for (Group g : groups) {
            n += g.items.size();
        }
        return n;
    }

    /** 某个 SN 是否已存在于任意组，返回所在组名，不存在返回 null。 */
    public static String groupOf(List<Group> groups, String value) {
        for (Group g : groups) {
            if (g.items.contains(value)) {
                return g.name;
            }
        }
        return null;
    }

    /** 单个分组复制：只输出 SN，每行一个，不带类别名。 */
    public static String textOf(Group g) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < g.items.size(); i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(g.items.get(i));
        }
        return sb.toString();
    }

    /** 全量复制：各组依次排列，组名作为分割线。空组跳过。 */
    public static String textAll(List<Group> groups) {
        StringBuilder sb = new StringBuilder();
        for (Group g : groups) {
            if (g.items.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append("\n\n");
            }
            sb.append(g.name).append("：");
            for (String s : g.items) {
                sb.append('\n').append(s);
            }
        }
        return sb.toString();
    }
}
