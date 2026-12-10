package radio.yl3ask.ft8yl.log;

import org.json.JSONException;
import org.json.JSONStringer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import radio.yl3ask.ft8yl.GeneralVariables;

/**
 * Wavelog's POST index.php/api/qso. Per its Api controller: 201 "created" on success; 400 "abort"
 * with "Duplicate for" when the same call, minute, band and mode already exists; 401/403 for a
 * bad key, read-only key or foreign station; other 400 "abort" when the QSO itself is invalid.
 */
final class WavelogUploader implements LogUploader {
    @Override public String service() { return "wavelog"; }

    @Override public boolean enabled() {
        return GeneralVariables.enableWavelog && !GeneralVariables.wavelogUrl.trim().isEmpty()
                && !GeneralVariables.wavelogApiKey.trim().isEmpty();
    }

    @Override public Outcome upload(String adif) throws IOException {
        String stationId = GeneralVariables.wavelogStationId.trim();
        String body;
        try {
            body = new JSONStringer().object()
                    .key("key").value(GeneralVariables.wavelogApiKey.trim())
                    .key("station_profile_id").value(stationId.matches("\\d+") ? (Object) Long.parseLong(stationId) : stationId)
                    .key("type").value("adif")
                    .key("string").value(adif)
                    .endObject().toString();
        } catch (JSONException e) {
            return Outcome.rejected(e.getMessage());
        }
        ThirdPartyService.HttpResult reply = ThirdPartyService.exchange("POST",
                ThirdPartyService.wavelogApi(GeneralVariables.wavelogUrl) + "qso", "application/json",
                body.getBytes(StandardCharsets.UTF_8));
        return UploadReplies.wavelog(reply.code, reply.body);
    }
}
