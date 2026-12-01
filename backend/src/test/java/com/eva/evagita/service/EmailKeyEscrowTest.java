package com.eva.evagita.service;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class EmailKeyEscrowTest {
 @TempDir Path directory;
 final Path script=Path.of(System.getProperty("basedir")).getParent().resolve("deploy/recovery/key-escrow.py");
 Path secret(String name,String value)throws Exception{
  Path file=directory.resolve(name);Files.createFile(file,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
  Files.writeString(file,value);return file;
 }
 int invoke(String action,Path input,Path output,Path pass,String key)throws Exception{
  Process process=new ProcessBuilder("python3",script.toString(),action,"--input",input.toString(),
      "--output",output.toString(),"--passphrase-file",pass.toString()).redirectErrorStream(true).start();
  String text=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
  assertThat(process.waitFor(30,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
  assertThat(text.contains(key)||text.contains(Files.readString(pass).strip())).isFalse();
  return process.exitValue();
 }
 @Test void protectedEscrowRecoversAfterSourceFileLossWithoutSourceOrKeyLeak()throws Exception{
  Files.setPosixFilePermissions(directory,PosixFilePermissions.fromString("rwx------"));
  String key=Base64.getEncoder().encodeToString(new java.security.SecureRandom().generateSeed(32));
  Path original=secret("original",key+"\n");
  Path unlock=secret("unlock",Base64.getEncoder().encodeToString(new java.security.SecureRandom().generateSeed(32))+"\n");
  Path envelope=directory.resolve("escrow.gpg");
  UUID id=UUID.randomUUID();
  String plaintext="fixture@example.invalid\n"+"T".repeat(43);
  String payload=new EmailOutbox(null,key,com.eva.evagita.SyntheticEmailKeys.fingerprint(key)).encrypt(id,plaintext);
  assertThat(invoke("seal",original,envelope,unlock,key)).isZero();
  assertThat(new String(Files.readAllBytes(envelope),java.nio.charset.StandardCharsets.ISO_8859_1).contains(key)).isFalse();
  Files.delete(original);assertThat(Files.exists(original)).isFalse(); // Own disposable source only.
  Path restored=directory.resolve("restored");
  assertThat(invoke("recover",envelope,restored,unlock,key)).isZero();
  String recovered=Files.readString(restored).strip();
  assertThat(java.security.MessageDigest.isEqual(Base64.getDecoder().decode(key),Base64.getDecoder().decode(recovered))).isTrue();
  String[] material=new EmailOutbox(null,recovered,com.eva.evagita.SyntheticEmailKeys.fingerprint(key)).decrypt(id,payload);
  assertThat((material[0]+"\n"+material[1]).equals(plaintext)).isTrue();
  assertThat(Files.getPosixFilePermissions(restored)).isEqualTo(PosixFilePermissions.fromString("rw-------"));
  assertThat(invoke("recover",envelope,restored,unlock,key)).isNotZero();
  Path badPass=secret("bad-unlock",UUID.randomUUID().toString());
  assertThat(invoke("recover",envelope,directory.resolve("bad-key"),badPass,key)).isNotZero();
  assertThat(Files.exists(directory.resolve("bad-key"))).isFalse();
  byte[] corrupt=Files.readAllBytes(envelope);corrupt[corrupt.length-8]^=1;
  Files.write(envelope,corrupt);
  assertThat(invoke("recover",envelope,directory.resolve("corrupt-key"),unlock,key)).isNotZero();
  assertThat(Files.exists(directory.resolve("corrupt-key"))).isFalse();
  System.out.println("BATCH26 escrow LOCAL PASS: source-file loss, recovered identity/decrypt, wrong unlock/corruption/no-overwrite; actual off-host NOT VERIFIED");
 }
}
