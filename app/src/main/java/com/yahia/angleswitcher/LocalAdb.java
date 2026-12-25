package com.yahia.angleswitcher;

import android.content.Context;
import android.os.Build;
import android.util.Log;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Date;

import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import io.github.muntashirakon.adb.AdbStream;

/** Connects to this phone's own Wireless debugging with a key kept in the app's private folder. */
final class LocalAdb extends AbsAdbConnectionManager {
    private static final long TEN_YEARS = 3650L * 24 * 60 * 60 * 1000;

    private final PrivateKey privateKey;
    private final Certificate certificate;

    LocalAdb(Context context) throws Exception {
        setApi(Build.VERSION.SDK_INT);
        File keyFile = new File(context.getNoBackupFilesDir(), "adb.key");
        File certificateFile = new File(context.getNoBackupFilesDir(), "adb.crt");
        if (!keyFile.exists() || !certificateFile.exists()) createKey(keyFile, certificateFile);
        privateKey = KeyFactory.getInstance("RSA").generatePrivate(
                new PKCS8EncodedKeySpec(Files.readAllBytes(keyFile.toPath())));
        certificate = CertificateFactory.getInstance("X.509").generateCertificate(
                new ByteArrayInputStream(Files.readAllBytes(certificateFile.toPath())));
    }

    private static void createKey(File keyFile, File certificateFile) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        long now = System.currentTimeMillis();
        X500Name name = new X500Name("CN=Driver Switcher");
        X509CertificateHolder holder = new JcaX509v3CertificateBuilder(name, BigInteger.valueOf(now),
                new Date(now - 86400000L), new Date(now + TEN_YEARS), name, pair.getPublic())
                .build(new JcaContentSignerBuilder("SHA256withRSA").build(pair.getPrivate()));
        Files.write(keyFile.toPath(), pair.getPrivate().getEncoded());
        Files.write(certificateFile.toPath(), holder.getEncoded());
    }

    /** Runs one shell command and returns what it printed. */
    String run(String command) throws IOException, InterruptedException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (AdbStream stream = openStream("shell:" + command);
             InputStream in = stream.openInputStream()) {
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) > 0; ) output.write(buffer, 0, n);
        } catch (IOException e) {
            // The phone closes the stream when the command ends, which can surface as an error.
            if (output.size() == 0 && !isConnected()) throw e;
        }
        return new String(output.toByteArray(), StandardCharsets.UTF_8).trim();
    }

    /** The work is already done by now, so an error while closing must not count as a failed setup. */
    @Override
    public void close() {
        try {
            super.close();
        } catch (IOException e) {
            Log.w("DriverSetup", "Could not close the connection cleanly", e);
        }
    }

    @Override protected PrivateKey getPrivateKey() { return privateKey; }
    @Override protected Certificate getCertificate() { return certificate; }
    @Override protected String getDeviceName() { return "Driver Switcher"; }
}
