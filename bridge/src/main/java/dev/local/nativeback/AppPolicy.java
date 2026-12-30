package dev.local.nativeback;

import java.util.Set;

/** User choice and package identity. The risk list never enables a feature. */
final class AppPolicy {
    static final String PROBE="dev.local.backprobe";
    static final String MODULE="dev.local.nativeback", HOME="com.miui.home", UI="com.android.systemui";
    static final String GROUP="window_access_v1";
    private static final String NATIVE="native/";
    // Extra warning only. Never a recommended list, grant, or scope request.
    static final Set<String> WARN=Set.of("com.tencent.mobileqq","com.tencent.mm","com.ss.android.ugc.aweme",
            "com.tencent.qqmusic","com.netease.cloudmusic",
            "com.tencent.tim","com.tencent.qqlite","com.tencent.qzone","com.tencent.wework",
            "com.tencent.karaoke","com.tencent.qqlive","com.tencent.qgame","com.tencent.weishi",
            "com.sina.weibo","com.sina.weibolite","com.weico.international","com.xingin.xhs",
            "com.smile.gifmaker","com.kuaishou.nebula","com.ss.android.ugc.aweme.lite",
            "com.ss.android.ugc.live","com.ss.android.ugc.livelite","com.ss.android.article.news",
            "com.ss.android.article.lite","com.ss.android.ugc.pipixia","tv.danmaku.bili",
            "com.bilibili.app.in","com.bilibili.app.blue","com.bilibili.app.hd","com.bilibili.studio",
            "com.zhihu.android","com.baidu.tieba","com.douban.frodo","com.hupu.games",
            "com.coolapk.market","com.xiaomi.vipaccount","com.mihoyo.hyperion","com.taptap",
            "com.taptap.global","com.duowan.kiwi","com.douyu.star.douyutv","com.jifen.qukan",
            "com.okjike","cn.soulapp.android","com.immomo.momo","com.p1.mobile.putong",
            "cn.xiaochuankeji.tieba","com.taobao.idlefish","com.dianping.v1",
            "com.alibaba.android.rimet","com.tencent.wemeet.app","com.taou.maimai",
            "com.max.xiaoheihe","gov.pianzong.androidnga","com.lofter.android","com.netease.lofter");
    static final String RISK="部分平台可能将加载模块识别为第三方修改或作弊，导致账号受限或封禁。请确认愿意承担风险后再开启。";
    private AppPolicy(){}
    static boolean selectable(String name,int uid,boolean system){
        return name!=null && name.indexOf('.')>0 && name.indexOf(':')<0 && uid>=10000 && uid<99000
                && !system && !MODULE.equals(name) && !UI.equals(name) && !HOME.equals(name)
                && !"com.android.settings".equals(name) && !"com.android.permissioncontroller".equals(name);
    }
    static String key(String name){return "opt_"+name;}
    static String identity(int uid,long install){
        if(uid<10000 || uid>=99000 || install<=0)throw new IllegalArgumentException("identity");
        return uid+"/"+install;
    }
    // Older settings-only and window-specific grants never become app-wide grants.
    static String nativeGrant(String id){return NATIVE+id;}
    static boolean allows(String value, String id){
        return id!=null && !id.isEmpty() && nativeGrant(id).equals(value);
    }
    static boolean legacy(String value,String id){
        return id!=null && (("s/"+id).equals(value) || ("a/"+id).equals(value));
    }
    static boolean candidate(String value,int uid){
        return value!=null && value.startsWith(NATIVE+uid+"/");
    }
    static boolean ownsWindow(String process,int uid,String owner,int ownerUid){
        return uid==ownerUid && process!=null && process.equals(owner);
    }
    static boolean approved(String requested,boolean confirmed,boolean current,boolean inScope,
                            String original,String actual){
        return requested!=null && confirmed && current && inScope && original!=null && original.equals(actual);
    }
}
