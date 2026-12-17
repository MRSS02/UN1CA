package io.mesalabs.rezoss.nudge;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONObject;

/**
 * Recall actions for the Language Core route. ss_llm_1b can't write the
 * action JSON (every request ended in JSONException), so pull the fields
 * Samsung's validators need straight out of the message. Values are copied
 * verbatim so the SSCO grounding check still passes. No match returns null
 * and the caller fails the request, which hands it to Samsung's own
 * classifier (it still catches "send the photos" style requests).
 */
final class RecallRules {
    private RecallRules() {}

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE = Pattern.compile(
            "(?<![\\d-])(\\+\\d{1,3}[ -]?)?(0\\d{1,2}[ -]?\\d{3,4}[ -]?\\d{4}|1[5-9]\\d{2}-?\\d{4})(?![\\d-])");
    private static final Pattern CALL_WORDS = Pattern.compile("(?i)전화|연락\\s*(줘|주세요|바래|부탁|해)|콜|call|ring me|phone me");
    private static final Pattern NEGATION = Pattern.compile("(?i)하지\\s*마|말아\\s*줘|취소|안\\s*해도|필요\\s*없|don'?t|do not|cancel|never mind");

    // 서울시 강남구 테헤란로 123 / 대구 수성구 동대구로 100 / 1600 Amphitheatre Pkwy
    private static final Pattern ADDRESS = Pattern.compile(
            "(?:[가-힣]+(?:특별시|광역시|특별자치시|특별자치도|도|시)\\s+)?[가-힣]+(?:시|군|구)\\s+(?:[가-힣]+(?:구|읍|면|동)\\s+)?[가-힣0-9]+(?:로|길|대로)(?:\\s*\\d+(?:번?길)?)?(?:\\s*\\d+(?:-\\d+)?(?![가-힣\\d]))?(?:\\s*[가-힣0-9]+(?:빌딩|타워|센터|층|호))*"
            + "|\\d{1,5}\\s+[A-Z][A-Za-z]+(?:\\s+[A-Z][A-Za-z]+)*\\s+(?:St|Street|Ave|Avenue|Rd|Road|Blvd|Dr|Drive|Lane|Ln|Way|Pkwy)\\b[^\\n.!?]{0,40}");
    private static final Pattern PLACE_WORDS = Pattern.compile("(?i)주소|위치|여기로|이쪽으로|오시는\\s*길|찾아\\s*오|에서\\s*봐|address|directions|meet (me )?at");

    // 내일 오후 3시 / 12월 20일 14:00 / 다음주 금요일 저녁 7시 반 / tomorrow at noon
    private static final String DAY = "(?:오늘|내일|모레|글피|이번\\s*주|다음\\s*주|담주|다다음\\s*주)?\\s*(?:[월화수목금토일]요일)?";
    private static final String DATE = "(?:\\d{4}[년./-]\\s*)?\\d{1,2}\\s*(?:월|[./-])\\s*\\d{1,2}\\s*일?(?:\\s*\\([월화수목금토일]\\))?";
    private static final String TIME = "(?:(?:오전|오후|아침|점심|저녁|밤|새벽)\\s*)?(?:\\d{1,2}\\s*시(?:\\s*\\d{1,2}\\s*분|\\s*반)?|\\d{1,2}:\\d{2})";
    private static final Pattern WHEN_KO = Pattern.compile(
            "(?:" + DATE + "|(?:오늘|내일|모레|글피|이번\\s*주|다음\\s*주|담주|다다음\\s*주)(?:\\s*[월화수목금토일]요일)?|[월화수목금토일]요일)"
            + "(?:\\s*" + TIME + "|\\s*(?:아침|점심|저녁|밤|새벽)(?!\\s*\\d))?|" + TIME);
    private static final Pattern WHEN_EN = Pattern.compile(
            "(?i)\\b(?:today|tomorrow|tonight|next (?:week|monday|tuesday|wednesday|thursday|friday|saturday|sunday)|(?:on )?(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday))"
            + "(?: (?:at|by) \\d{1,2}(?::\\d{2})? ?(?:am|pm)?| (?:at )?noon| morning| evening| night)?"
            + "|\\b\\d{1,2}(?::\\d{2})? ?(?:am|pm)\\b");
    private static final Pattern EVENT = Pattern.compile(
            "(?i)[가-힣A-Za-z0-9]*(?:약속|회의|미팅|모임|회식|점심|저녁|식사|진료|예약|면접|수업|시험|상담|발표|파티|생일|결혼식|돌잔치|병원|치과|만나|보자|봬|뵙|일정)[가-힣]{0,3}"
            + "|\\b(?:meeting|lunch|dinner|appointment|interview|party|class|exam|call|coffee|birthday)\\b");
    private static final Pattern REMIND = Pattern.compile("(?i)잊지\\s*말고|까먹지\\s*말고|잊지\\s*마|기억해\\s*둬|챙겨|리마인드|알림\\s*설정|remind me( to)?|don'?t forget( to)?");
    // Stock (e1s/m1s) offers "View Calendar" for "오후 3시에 회의있어": a plan the
    // sender only mentions. Creating an event is for plans being made or confirmed.
    private static final Pattern CREATE = Pattern.compile(
            "(?i)(먹|보|만나|가|놀|하|잡|정하)자|할래|합시다|잡았|잡혔|정했|정하자|예약\\s*(되었|됐|완료|확정)|확정|등록\\s*(해|부탁)|일정\\s*추가"
            + "|let'?s|schedule|book(ed)?|confirmed|set up|put it on");
    private static final Pattern VIEW_CAL = Pattern.compile("(?i)일정\\s*(확인|봐|알려|있어|있나|어때)|시간\\s*(돼|되니|되나|괜찮|있어)|check (my |your )?(calendar|schedule)|are you free");

    /** The model-style JSON for the latest incoming message, or null. */
    static String extract(String message) {
        if (message == null) return null;
        String m = message.trim();
        if (m.isEmpty() || m.length() > 2000) return null;
        boolean negated = NEGATION.matcher(m).find();
        try {
            Matcher mail = EMAIL.matcher(m);
            if (mail.find() && !negated) return json("Mail", "mail", mail.group());

            Matcher phone = PHONE.matcher(m);
            if (phone.find() && CALL_WORDS.matcher(m).find() && !negated)
                return json("Call", "number", phone.group().trim());

            Matcher addr = ADDRESS.matcher(m);
            if (addr.find() && !negated) {
                String loc = addr.group().trim().replaceAll("[\\s,.]+$", "");
                if (loc.length() >= 6) return json("Browse Location", "location", loc);
            }

            String when = when(m);
            if (when != null && !negated) {
                Matcher rem = REMIND.matcher(m);
                if (rem.find()) {
                    String title = title(m, rem.end(), when);
                    if (title != null) return new JSONObject().put("action", "Set Reminder").put("title", title).put("start", when).toString();
                }
                if (VIEW_CAL.matcher(m).find()) return json("View Calendar", "start", when);
                Matcher ev = EVENT.matcher(m);
                String title = null;
                // a meal word is usually just the time ("저녁 7시"); prefer a real event noun
                while (ev.find()) {
                    String t = ev.group().trim().replaceAll("(하자|할래|합시다|입니다|이에요|예요|이야|이요|있어요|있어|해요|요|은|는|이|가|을|를|에|도)$", "");
                    if (t.length() < 2) continue;
                    boolean meal = t.matches("(?i)(점심|저녁|식사|lunch|dinner)");
                    if (title == null || (!meal && title.matches("(?i)(점심|저녁|식사|lunch|dinner)"))) title = t;
                    if (!meal) break;
                }
                if (title != null) {
                    if (!CREATE.matcher(m).find()) return json("View Calendar", "start", when);
                    if (title.length() > 40) title = title.substring(0, 40).trim();
                    return new JSONObject().put("action", "Create Calendar").put("type", "event")
                            .put("title", title).put("start", when).toString();
                }
            }
            if (negated) return "{\"action\":\"Unsafe\"}";
        } catch (Exception e) {
            return null;
        }
        return null;
    }

    private static String when(String m) {
        String best = null;
        for (Pattern p : new Pattern[] {WHEN_KO, WHEN_EN}) {
            Matcher w = p.matcher(m);
            while (w.find()) {
                String s = w.group().trim();
                if (s.isEmpty()) continue;
                if (best == null || s.length() > best.length()) best = s;
            }
        }
        return best;
    }

    // "잊지 말고 우유 사와 내일 아침" -> "우유 사와"
    private static String title(String m, int from, String when) {
        String rest = m.substring(from).replace(when, " ");
        rest = rest.replaceAll("(?i)^\\s*(to\\s+)?", "").split("[.!?\\n]")[0]
                .replaceAll("\\s+(꼭|좀)\\s+", " ").trim();
        if (rest.length() < 2) return null;
        if (rest.length() > 40) rest = rest.substring(0, 40).trim();
        return m.contains(rest) ? rest : null;
    }

    private static String json(String action, String key, String value) throws Exception {
        return new JSONObject().put("action", action).put(key, value).toString();
    }
}
