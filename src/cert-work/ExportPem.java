
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.*;
import java.util.Base64;

public class ExportPem {
    static void writePem(String type, byte[] data, String file)
            throws Exception {
        String encoded = Base64.getMimeEncoder(64, new byte[]{'\n'})
                .encodeToString(data);
        Files.writeString(Path.of(file),
                "-----BEGIN " + type + "-----\n" +
                        encoded + "\n-----END " + type + "-----\n");
    }

    public static void main(String[] args) throws Exception {
        String password = args[1];

        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(Path.of(args[0]))) {
            ks.load(in, password.toCharArray());
        }

        PrivateKey key = (PrivateKey) ks.getKey(
                "splunk-localhost", password.toCharArray());

        X509Certificate cert = (X509Certificate)
                ks.getCertificate("splunk-localhost");

        writePem("PRIVATE KEY", key.getEncoded(), "splunk-key.pem");
        writePem("CERTIFICATE", cert.getEncoded(), "splunk-cert.pem");

        Files.writeString(Path.of("splunk-server.pem"),
                Files.readString(Path.of("splunk-cert.pem")) +
                        Files.readString(Path.of("splunk-key.pem")));
    }
}
