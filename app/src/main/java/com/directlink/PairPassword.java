package com.directlink;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
/** Deterministic derivation is required for offline discovery across devices. */
final class PairPassword {
 static final int MIN=8, MAX=128;
 static String derive(String password)throws Exception {
  if(password.length()<MIN||password.length()>MAX||password.trim().isEmpty())throw new IllegalArgumentException("Choose a password of 8–128 characters");
  char[] chars=password.toCharArray();
  PBEKeySpec spec=new PBEKeySpec(chars,"DirectLink-v6-pairing-password".getBytes(StandardCharsets.UTF_8),600000,128);
  try{return Wire.hex(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded());}
  finally{spec.clearPassword();Arrays.fill(chars,'\0');}
 }
}
