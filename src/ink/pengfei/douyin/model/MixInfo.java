package ink.pengfei.douyin.model;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 创作者合集 / 专辑元数据（/aweme/v1/web/mix/list/ 与作品内嵌 mix_info）。 */
public class MixInfo {
    public String mixId = "";
    public String mixName = "";
    public String desc = "";
    public String cover = "";
    public int currentEpisode;
    public int updatedToEpisode;
    public long playVv;
    public long collectVv;
    public long updateTime;

    public static MixInfo from(JSONObject o) {
        if (o == null) return null;
        String id = Aweme.optId(o, "mix_id");
        if (id.isEmpty()) return null;
        MixInfo m = new MixInfo();
        m.mixId = id;
        m.mixName = o.optString("mix_name", "").trim();
        m.desc = o.optString("desc", "").trim();
        m.cover = Aweme.firstUrl(o.optJSONObject("cover_url"));
        if (m.cover.isEmpty()) m.cover = Aweme.firstUrl(o.optJSONObject("icon_url"));
        m.updateTime = o.optLong("update_time", 0L);
        JSONObject statis = o.optJSONObject("statis");
        if (statis != null) {
            m.currentEpisode = statis.optInt("current_episode", 0);
            m.updatedToEpisode = statis.optInt("updated_to_episode", 0);
            m.playVv = statis.optLong("play_vv", 0L);
            m.collectVv = statis.optLong("collect_vv", 0L);
        }
        return m;
    }

    public static List<MixInfo> list(JSONArray arr) {
        List<MixInfo> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            MixInfo m = from(arr.optJSONObject(i));
            if (m != null && !m.mixId.isEmpty()) out.add(m);
        }
        return out;
    }
}
