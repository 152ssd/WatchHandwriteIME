package com.watchhw.ime.engine;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Compact Simplified Chinese frequency booster + next-character phrase associations
 * (zero external dictionary bloat, improves everyday watch handwriting ranking dramatically!).
 */
public final class ChineseLexicon {

    // Top ~1,200 highest-frequency Simplified Chinese characters (modern Chinese + study/tech terms)
    private static final String TIER1_COMMON =
            "的一是不了人我在有他这为之大来以个中上们到说国和地也子时道出而要于就下得可你年生"
            + "自会那后能对着事其里所去行过家十用发天如然作方成者多日都三小军二无同么经法当起"
            + "与好看学进种将还分此心前面又定见只主没公从动头面本问力理尔点文几定本公特做外孩"
            + "相西果走将月十实向声车全信重三机工物气每并别真打太新比才便夫再书部水像眼等体却"
            + "加电主界门利海受听表德少克代员许稜先口由死安写性马光白或住难望教命花结乐色更拉"
            + "东神记处让母父应直字场平报友关放至张认接告入笑内英军候民岁往何度山觉路带万男边"
            + "风解叫任金快原吃妈变通师立象数四失满战远格士音轻目条呢病始达深完今提求清王化空"
            + "业思切怎非找片罗钱紶吗语元喜曾离飞科言干流欢约各即指合反题必该论交终林请医晚制"
            + "球决窢传画保读运及则房早院量苦火布品近坐产答星精视五连司巴奇管类未朋且婚台夜青"
            + "北队久乎越落尽形影红爸百令周吧识步希亚术留市半热送兴造谈容极随演收首根讲整式取"
            + "照办强石古华拿计您装似足双妻尼转诉米称丽客南领节衣站黑刻统断福城故历惊脸选包紧"
            + "争另建维绝树系伤示愿持千史谁准联妇纪基买志静阿诗独复痛消社算义竟确酒需单治卡幸"
            + "兰念举仅钟怕共毛句息功官待究跟穿室易游程号居考突皮哪费倒价图具刚脑永歌响商礼细"
            + "专黄块脚味灵改据般破引食仍存众注笔甚某沉血备习校默务土微娘须试怀料调广蜖苏显赛"
            + "查密议底列富梦错座参八除跑亮假印设线温虽掉京初养香停际致阳纸李纳验助激够严证帝"
            + "饭忘趣支春集丈木研班普导顿睡展跳获艺六波察群皇段急庭创区奥器谢弟店否害草排背止"
            + "组州朝封睛板角况曲馆育忙质河续哥呼若推境遇雨标姐充围案伦护冷警贝著雪索剧啊船险"
            + "烟依斗值帮汉慢佛肯闻唱沙局伯族低玩资屋击速顾泪洲团圣旁堂兵七露园牛哭旅街劳型烈"
            + "姑陈莫鱼异抱宝权鲁简态级票怪寻杀律胜份汽右洋范床舞秘午登楼贵吸责例追较职属渐左"
            + "录丝牙党继托赶章智冲叶胡吉卖坚喝肉遗救修松临藏担戏善卫药悲敢靠伊村戴词森耳差短"
            + "祖云规窗散迷油旧适乡架恩投弹铁博雷府压超负勒杂醒洗采毫嘴毕九冰既状乱景席珍童顶"
            + "派素脱农疑练按犯拍征坏骨余承置臓彩灯巨琴免环姆暗换技翻束增忍餐洛塞缺忆判欧层付"
            + "阵玛批岛项狗休懂武革良恶恋委拥娜妙探呀营退摇弄桌熟诺宣银势奖宫忽套康供优课鸟喊"
            + "降夏困刘罪亡鞋健模败伴守挥鲜财孤枪禁恐伙杰迹妹藸遍盖副坦牌江顺秋萨菜划授归浪听"
            + "凡预奶雄升碃编典袋莱含盛济蒙棋端腿招释介烧误概统率方差均期望分布独立随机变量正态"
            + "泊松指数均匀矩阵积分微求导极限函数方程几何三角向量集合子集元素定理证明推论计算公式"
            + "密码微信设置手写键盘拼音搜索收藏书签目录文件夹新建删除重命名编辑复制移动保存关闭开启";

    // Standalone radical strokes that frequently steal top-1 from normal characters on 1-2 strokes
    private static final String RADICAL_PENALTY = "丨丶丿亅乚乛⺀亻刂凵乂乜丄亠卩厶丂丩丷厂广匚匸卜勹匕";

    private static final Set<Character> TIER1_SET = new HashSet<>(2048);
    private static final Set<Character> RADICAL_SET = new HashSet<>(64);
    private static final Map<Character, String> ASSOCIATIONS = new HashMap<>(128);

    static {
        for (int i = 0; i < TIER1_COMMON.length(); i++) {
            TIER1_SET.add(TIER1_COMMON.charAt(i));
        }
        for (int i = 0; i < RADICAL_PENALTY.length(); i++) {
            RADICAL_SET.add(RADICAL_PENALTY.charAt(i));
        }

        // High-frequency Chinese next-character associations for rapid watch input
        putAssoc('你', "好们的呢吧");
        putAssoc('我', "们的是要不在");
        putAssoc('他', "们的说在");
        putAssoc('她', "们的在");
        putAssoc('这', "个样些里次");
        putAssoc('那', "个些里么就");
        putAssoc('什', "么");
        putAssoc('怎', "么样");
        putAssoc('为', "什么了何");
        putAssoc('可', "以能是爱");
        putAssoc('不', "是能要会行知");
        putAssoc('没', "有关系事法");
        putAssoc('有', "点些关时没");
        putAssoc('今', "天年后日");
        putAssoc('明', "天白年日");
        putAssoc('昨', "天晚日");
        putAssoc('现', "在实象场");
        putAssoc('时', "间候刻期");
        putAssoc('大', "家小约概学");
        putAssoc('小', "时说学心");
        putAssoc('手', "表机写动");
        putAssoc('表', "盘示阅面冠");
        putAssoc('输', "入出送");
        putAssoc('入', "法口门");
        putAssoc('中', "文国间心");
        putAssoc('英', "文语国");
        putAssoc('数', "学据字量理");
        putAssoc('学', "习生校院");
        putAssoc('概', "率念括况");
        putAssoc('率', "为是的值");
        putAssoc('统', "计一系");
        putAssoc('随', "机时便后");
        putAssoc('机', "变会率器");
        putAssoc('变', "量化成更");
        putAssoc('分', "布析数别");
        putAssoc('布', "律函局置");
        putAssoc('正', "态确常品");
        putAssoc('泊', "松车");
        putAssoc('指', "数标示定");
        putAssoc('均', "匀值衡");
        putAssoc('方', "差程法向式");
        putAssoc('期', "望间待末");
        putAssoc('独', "立特自");
        putAssoc('相', "互关对同");
        putAssoc('互', "不相联");
        putAssoc('条', "件目款");
        putAssoc('事', "件情实故");
        putAssoc('密', "度码切");
        putAssoc('函', "数式");
        putAssoc('极', "限端大");
        putAssoc('积', "分极累");
        putAssoc('微', "分信小");
        putAssoc('求', "解导和值");
        putAssoc('计', "算划时");
        putAssoc('公', "式司共开");
        putAssoc('定', "理义位期");
        putAssoc('题', "目库解");
        putAssoc('问', "题号好");
        putAssoc('答', "案复应");
        putAssoc('选', "择项取");
        putAssoc('填', "空写补");
        putAssoc('判', "断定决");
        putAssoc('考', "试虑核");
        putAssoc('文', "件本档字");
        putAssoc('搜', "索寻查");
        putAssoc('查', "找看询");
        putAssoc('设', "置计备");
        putAssoc('收', "藏到集");
        putAssoc('书', "签架本");
        putAssoc('目', "录标前");
        putAssoc('新', "建增闻");
        putAssoc('删', "除掉去");
        putAssoc('保', "存护持");
        putAssoc('返', "回还");
        putAssoc('继', "续承");
        putAssoc('阅', "读览");
        putAssoc('深', "度入夜");
        putAssoc('思', "考想路");
        putAssoc('历', "史经");
        putAssoc('对', "话的错于");
        putAssoc('好', "的吧吗看");
        putAssoc('谢', "谢你");
        putAssoc('请', "问求帮");
        putAssoc('帮', "我助忙");
        putAssoc('一', "个下起定般页");
        putAssoc('第', "一二三四次");
        putAssoc('最', "好大近多新");
        putAssoc('已', "经完知");
        putAssoc('正', "在确态常");
    }

    private static void putAssoc(char key, String nextChars) {
        ASSOCIATIONS.put(key, nextChars);
    }

    private ChineseLexicon() {}

    public static double frequencyBonus(char ch) {
        if (RADICAL_SET.contains(ch)) {
            return -0.22;
        }
        if (TIER1_SET.contains(ch)) {
            return 0.10;
        }
        // Standard CJK Unified Ideographs block (not Extension A/B rare chars)
        if (ch >= '\u4E00' && ch <= '\u9FA5') {
            return 0.0;
        }
        return -0.15;
    }

    public static char[] getAssociations(char prevChar) {
        String s = ASSOCIATIONS.get(prevChar);
        if (s == null || s.isEmpty()) {
            return new char[0];
        }
        return s.toCharArray();
    }

    public static final char[] QUICK_PUNCTUATION = new char[]{
            '，', '。', '？', '！', '、', '：', '；', '（', '）', '“', '”'
    };
}
