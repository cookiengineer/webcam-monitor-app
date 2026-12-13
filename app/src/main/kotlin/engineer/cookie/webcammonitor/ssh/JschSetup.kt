package engineer.cookie.webcammonitor.ssh

import com.jcraft.jsch.JSch

/**
 * Forces JSch onto the BouncyCastle Ed25519 implementation. Android reports
 * Java 8 and has no usable platform Ed25519 key generator, while the JVM tests
 * should exercise the same code path as the device.
 */
internal object JschSetup {
    @Synchronized
    fun configure() {
        runCatching {
            JSch.setConfig(
                "keypairgen.eddsa",
                "com.jcraft.jsch.bc.KeyPairGenEdDSA",
            )
        }
        runCatching {
            JSch.setConfig(
                "ssh-ed25519",
                "com.jcraft.jsch.bc.SignatureEd25519",
            )
        }
    }
}
