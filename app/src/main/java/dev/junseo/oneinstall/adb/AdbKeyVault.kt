package dev.junseo.oneinstall.adb

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

/** ADB needs an exportable RSA key. Its encoded bytes are only persisted under Keystore AES-GCM. */
internal class AdbKeyVault(context: Context, private val testNamespace: String = "") {
    data class Identity(val privateKey: PrivateKey, val certificate: X509Certificate)
    private val file = AtomicFile(java.io.File(context.noBackupFilesDir, "adb-identity$testNamespace.enc"))
    private val alias = "oneinstall-adb-wrap-v1$testNamespace"
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    @Volatile private var cached: Identity? = null

    @Synchronized fun identity(): Identity {
        cached?.let { return it }
        if (file.baseFile.exists()) {
            // Corrupt/encryption-invalid files require an explicit reset; never silently replace trust.
            val cipherText = file.readFully()
            val input = DataInputStream(ByteArrayInputStream(cipherText))
            require(input.readInt() == FORMAT) { "저장된 연결 정보 형식을 확인할 수 없어요. 연결 정보를 초기화해 주세요." }
            val ivSize = input.readUnsignedByte()
            require(ivSize == 12)
            val iv = ByteArray(ivSize).also { input.readFully(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, wrappingKey(), GCMParameterSpec(128, iv))
            val clear = cipher.doFinal(input.readBytes())
            try {
                val data = DataInputStream(ByteArrayInputStream(clear))
                val keySize = data.readInt().also { require(it in 1..16384) }
                val encodedKey = ByteArray(keySize).also { data.readFully(it) }
                try {
                    val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(encodedKey))
                    val certificate = CertificateFactory.getInstance("X.509")
                        .generateCertificate(data) as X509Certificate
                    return Identity(key, certificate).also { cached = it }
                } finally { encodedKey.fill(0) }
            } finally { clear.fill(0) }
        }
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048, SecureRandom()) }.generateKeyPair()
        val now = System.currentTimeMillis()
        val subject = X500Name("CN=OneInstall")
        val builder = JcaX509v3CertificateBuilder(subject, BigInteger(160, SecureRandom()).abs().add(BigInteger.ONE),
            Date(now - 86_400_000L), Date(now + 10L * 365 * 86_400_000L), subject, pair.public)
        val holder = builder.build(JcaContentSignerBuilder("SHA256withRSA").build(pair.private))
        val identity = Identity(pair.private, JcaX509CertificateConverter().getCertificate(holder))
        save(identity)
        cached = identity
        return identity
    }

    private fun save(identity: Identity) {
        val plain = ByteArrayOutputStream().also { stream ->
            DataOutputStream(stream).use { out ->
                val key = identity.privateKey.encoded
                try { out.writeInt(key.size); out.write(key); out.write(identity.certificate.encoded) }
                finally { key.fill(0) }
            }
        }.toByteArray()
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
            val ciphertext = cipher.doFinal(plain)
            val stream = file.startWrite()
            try {
                DataOutputStream(stream).apply {
                    writeInt(FORMAT); writeByte(cipher.iv.size); write(cipher.iv); write(ciphertext); flush()
                }
                file.finishWrite(stream)
            } catch (error: Throwable) { file.failWrite(stream); throw error }
        } finally { plain.fill(0) }
    }

    private fun wrappingKey(): SecretKey {
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }

    @Synchronized fun clear() {
        cached = null
        file.delete()
        if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
    }
    private companion object { const val FORMAT = 0x4f494431 }
}
