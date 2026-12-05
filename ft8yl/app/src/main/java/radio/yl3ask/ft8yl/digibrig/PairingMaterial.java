package radio.yl3ask.ft8yl.digibrig;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;

/** A certificate and token imported from files selected by the user. */
public final class PairingMaterial {
    private static final int CERTIFICATE_LIMIT = 64 * 1024;
    private static final int TOKEN_LIMIT = 4096;
    private final byte[] certificate;
    private final String token;

    private PairingMaterial(byte[] certificate, String token) {
        this.certificate = certificate;
        this.token = token;
    }

    public static PairingMaterial read(InputStream certificate, InputStream token)
            throws IOException {
        byte[] certificateData = readLimited(certificate, CERTIFICATE_LIMIT);
        byte[] tokenData = readLimited(token, TOKEN_LIMIT);
        try {
            X509Certificate parsed = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(certificateData));
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(tokenData)).toString().trim();
            if (text.getBytes(StandardCharsets.UTF_8).length < 32) {
                throw new IOException("Digibrig token must contain at least 32 bytes");
            }
            return new PairingMaterial(parsed.getEncoded(), text);
        } catch (CertificateException | CharacterCodingException | ClassCastException error) {
            throw new IOException("Invalid Digibrig certificate or token", error);
        }
    }

    public byte[] certificateDer() { return certificate.clone(); }
    public String token() { return token; }

    private static byte[] readLimited(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() + count > limit) throw new IOException("Pairing file is too large");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }
}
