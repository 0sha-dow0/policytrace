package com.policytrace.signing.docusign;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.InvalidKeyException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/**
 * Reads the key file that DocuSign hands out. It holds a bare RSA key (PKCS#1), but Java only reads keys inside
 * an envelope that names the kind of key (PKCS#8). So this class adds that envelope.
 */
final class PrivateKeys {

	private static final String BEGIN = "-----BEGIN RSA PRIVATE KEY-----";

	private static final String END = "-----END RSA PRIVATE KEY-----";

	/** Version 0, then "this is an RSA key" with no further options. The same bytes for every RSA key. */
	private static final byte[] RSA_LABEL = { 0x02, 0x01, 0x00, 0x30, 0x0D, 0x06, 0x09, 0x2A, (byte) 0x86, 0x48,
			(byte) 0x86, (byte) 0xF7, 0x0D, 0x01, 0x01, 0x01, 0x05, 0x00 };

	private static final int SEQUENCE = 0x30;

	private static final int OCTET_STRING = 0x04;

	private PrivateKeys() {
	}

	/** @param base64Pem the whole key file, as base64 */
	static PrivateKey read(String base64Pem) throws GeneralSecurityException {
		String pem = new String(Base64.getDecoder().decode(base64Pem.strip()), StandardCharsets.US_ASCII).strip();
		if (!pem.startsWith(BEGIN) || !pem.endsWith(END)) {
			throw new InvalidKeyException("Not an RSA key file.");
		}
		byte[] key = Base64.getMimeDecoder().decode(pem.substring(BEGIN.length(), pem.length() - END.length()));
		byte[] wrapped = block(SEQUENCE, RSA_LABEL, block(OCTET_STRING, key));
		return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(wrapped));
	}

	/** One block of a key file: its kind, its length, then its content. */
	private static byte[] block(int kind, byte[]... contents) {
		ByteArrayOutputStream content = new ByteArrayOutputStream();
		for (byte[] part : contents) {
			content.writeBytes(part);
		}
		ByteArrayOutputStream block = new ByteArrayOutputStream();
		block.write(kind);
		// 0x82 says that the length follows in 2 bytes, enough for every usual key size.
		block.write(0x82);
		block.write(content.size() >> 8);
		block.write(content.size());
		block.writeBytes(content.toByteArray());
		return block.toByteArray();
	}

}
