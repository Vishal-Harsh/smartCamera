import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Arrays;
public final class Signer {
    public static void main(String[] args) throws Exception {
        Path dir=Path.of(args[0]);
        Path input=dir.resolve("signed.bin");
        byte[] bytes=Files.readAllBytes(input);
        Signature signer=Signature.getInstance("SHA256withRSA");
        if(args[1].equals("sign")){
            char[] pass=System.getenv("STUDIO_STORE_PASSWORD").toCharArray();
            KeyStore store=KeyStore.getInstance(new File(dir.toFile(),"studio.p12"),pass);
            var cert=store.getCertificate("studio");
            Files.write(dir.resolve("cert.der"),cert.getEncoded());
            Files.write(dir.resolve("key.der"),cert.getPublicKey().getEncoded());
            signer.initSign((PrivateKey)store.getKey("studio",pass));
            Arrays.fill(pass,' ');
            signer.update(bytes);
            Files.write(dir.resolve("signature.bin"),signer.sign());
        }else{
            X509Certificate cert;
            try(InputStream in=Files.newInputStream(dir.resolve("cert.der"))){
                cert=(X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(in);
            }
            cert.checkValidity();
            cert.verify(cert.getPublicKey());
            if(!Arrays.equals(cert.getPublicKey().getEncoded(),Files.readAllBytes(dir.resolve("key.der"))))throw new IOException("Public key mismatch");
            signer.initVerify(cert);
            signer.update(bytes);
            if(!signer.verify(Files.readAllBytes(dir.resolve("signature.bin"))))throw new IOException("Bad signature");
            System.out.println("JDK verified APK signer and signature");
        }
    }
}
