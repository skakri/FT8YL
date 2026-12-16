package radio.yl3ask.ft8yl.log;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import radio.yl3ask.ft8yl.settings.Settings;

/** Sends QSOs; the reply is judged by UploadReplies.qrz. */
final class QrzUploader implements LogUploader {
    private static final String URL = "https://logbook.qrz.com/api";

    @Override public String service() { return "qrz"; }

    @Override public boolean enabled(Settings settings) {
        return settings.qrz && !settings.qrzApiKey.trim().isEmpty();
    }

    @Override public Outcome upload(Settings settings, String adif) throws IOException {
        String form = "KEY=" + URLEncoder.encode(settings.qrzApiKey.trim(), "UTF-8")
                + "&ACTION=INSERT&ADIF=" + URLEncoder.encode(adif, "UTF-8");
        ThirdPartyService.HttpResult reply = ThirdPartyService.exchange("POST", URL,
                "application/x-www-form-urlencoded", form.getBytes(StandardCharsets.UTF_8));
        return UploadReplies.qrz(reply.code, reply.body);
    }
}
