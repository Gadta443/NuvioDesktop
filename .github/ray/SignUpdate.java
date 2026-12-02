import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/**
 * Signs this fork's Mac app updates (Ed25519; run with JDK 17+):
 *   java SignUpdate.java keygen <private key file>     prints the public key, for NUVIO_UPDATE_PUBLIC_KEY
 *   java SignUpdate.java sign <private key file> <file>   writes <file>.sig (base64)
 * The app checks the .sig against the public key built into it (AppUpdaterPlatform.desktop.kt) before installing.
 */
public class SignUpdate {
    public static void main(String[] args) throws Exception {
        Path key = Path.of(args[1]);
        if (args[0].equals("keygen")) {
            var pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
            Files.write(key, pair.getPrivate().getEncoded());
            Files.setPosixFilePermissions(key, PosixFilePermissions.fromString("rw-------"));
            System.out.println(Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
        } else {
            var privateKey = KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(key)));
            var signer = Signature.getInstance("Ed25519");
            signer.initSign(privateKey);
            Path file = Path.of(args[2]);
            signer.update(Files.readAllBytes(file));
            Files.writeString(Path.of(file + ".sig"), Base64.getEncoder().encodeToString(signer.sign()));
        }
    }
}
