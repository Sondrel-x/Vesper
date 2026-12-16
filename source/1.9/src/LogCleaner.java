import java.util.regex.Pattern;

/** Removes account details, server addresses and home folders from logs before sharing. */
final class LogCleaner {
    private static final Pattern JWT=Pattern.compile("eyJ[\\w-]{8,}\\.[\\w-]{8,}\\.[\\w-]{8,}");
    private static final Pattern TOKEN=Pattern.compile("(?i)(access[_ ]?token|accessToken|session|xuid|clientId)([\"':= ]+)[\\w.-]{6,}");
    private static final Pattern IPV4=Pattern.compile("\\b(?:\\d{1,3}\\.){3}\\d{1,3}(?::\\d{2,5})?\\b");
    private static final Pattern UUID_RE=Pattern.compile("\\b[0-9a-fA-F]{8}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{12}\\b");
    static String clean(String text,String username){
        text=JWT.matcher(text).replaceAll("<token>");
        text=TOKEN.matcher(text).replaceAll("$1$2<hidden>");
        text=IPV4.matcher(text).replaceAll(m->m.group().startsWith("127.")||m.group().startsWith("0.")?m.group():"<server>");
        text=UUID_RE.matcher(text).replaceAll("<uuid>");
        String home=System.getProperty("user.home");
        if(home!=null&&home.length()>3)text=text.replace(home,"~");
        if(username!=null&&username.length()>=3)text=text.replaceAll("(?i)\\b"+Pattern.quote(username)+"\\b","<player>");
        return text;
    }
}
