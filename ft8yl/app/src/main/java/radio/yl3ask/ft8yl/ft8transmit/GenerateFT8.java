package radio.yl3ask.ft8yl.ft8transmit;

/**
 * FT8 callsign helpers used when packing transmit messages.
 * @author BGY70Z
 * @date 2023-03-20
 */
public class GenerateFT8 {

    public static int checkI3ByCallsign(String callsign) {
        String substring = callsign.substring(callsign.length() - 2);
        if (substring.equals("/P")) {
            if (callsign.length() <= 8) {
                return 2;// i3=2 message
            } else {
                return 4;// nonstandard callsign
            }
        }
        if (substring.equals("/R")) {
            if (callsign.length() <= 8) {
                return 1;// i3=1 message
            } else {
                return 4;// nonstandard callsign
            }
        }
        if (callsign.contains("/")) {// any suffix other than /P or /R is nonstandard
            return 4;
        }
        if (callsign.length() > 6) {// longer than 6 characters is nonstandard
            return 4;
        }
        if (callsign.length() == 0) {// no callsign means free text
            return 0;
        }
        return 1;
    }

    /**
     * Whether the callsign is a standard FT8 callsign.
     *
     * @param callsign callsign
     * @return true if standard
     */
    public static boolean checkIsStandardCallsign(String callsign) {
        String temp;
        if (callsign.endsWith("/P") || callsign.endsWith("/R")){
            temp=callsign.substring(0,callsign.length()-2);
        }else {
            temp=callsign;
        }
        // FT8: a one- or two-character prefix (at least one a letter), a digit, and a suffix of up to three letters.
        return temp.matches("[A-Z0-9]?[A-Z0-9][0-9][A-Z][A-Z0-9]?[A-Z]?");
    }
}
