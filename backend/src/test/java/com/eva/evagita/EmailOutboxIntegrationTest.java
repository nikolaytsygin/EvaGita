package com.eva.evagita;

import com.eva.evagita.model.User;
import com.eva.evagita.repository.UserRepository;
import com.eva.evagita.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

@SpringBootTest(properties={"spring.flyway.enabled=true","spring.jpa.hibernate.ddl-auto=validate",
 "outbox.dispatch-enabled=false","app.email-outbox.worker-enabled=false",
 "app.email-verification.from=sender@example.invalid","app.email-verification.public-url=https://evagita.ru",
 "spring.mail.properties[mail.smtp.timeout]=1000","spring.mail.properties[mail.smtp.connectiontimeout]=1000",
 "spring.mail.properties[mail.smtp.writetimeout]=1000"})
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class EmailOutboxIntegrationTest {
 static final PostgreSQLContainer<?> PG=new PostgreSQLContainer<>("postgres:17");
 static final RabbitMQContainer MQ=new RabbitMQContainer("rabbitmq:4.3.6-management");
 static final GenericContainer<?> SINK=new GenericContainer<>("axllent/mailpit:v1.27.8").withExposedPorts(1025,8025);
 static final String KEY=Base64.getEncoder().encodeToString(new java.security.SecureRandom().generateSeed(32));
 static { PG.start(); MQ.start(); SINK.start(); }
 @DynamicPropertySource static void properties(DynamicPropertyRegistry p) {
  p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);p.add("spring.datasource.password",PG::getPassword);
  p.add("spring.rabbitmq.host",MQ::getHost);p.add("spring.rabbitmq.port",MQ::getAmqpPort);
  p.add("spring.rabbitmq.username",MQ::getAdminUsername);p.add("spring.rabbitmq.password",MQ::getAdminPassword);
  p.add("spring.mail.host",SINK::getHost);p.add("spring.mail.port",()->SINK.getMappedPort(1025));p.add("app.email-outbox.key",()->KEY);p.add("app.email-outbox.key-sha256",()->{try{return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(KEY)));}catch(Exception e){throw new IllegalStateException();}});
 }
 @Autowired JdbcTemplate jdbc;
 @Autowired UserService userService;
 @Autowired UserRepository users;
 @Autowired EmailVerificationService verification;
 @Autowired PasswordRecoveryService recovery;
 @Autowired EmailOutboxWorker worker;
 @org.springframework.test.context.bean.override.mockito.MockitoSpyBean EmailOutbox outbox;
 @Autowired JavaMailSenderImpl sender;
 @Autowired EmailVerificationMail delivery;
 @Autowired PlatformTransactionManager manager;
 final ObjectMapper json=new ObjectMapper();
 final HttpClient http=HttpClient.newHttpClient();
 @BeforeEach void reset() throws Exception {
  sender.setHost(SINK.getHost());sender.setPort(SINK.getMappedPort(1025));
  jdbc.execute("TRUNCATE email_outbox,email_verification_tokens,password_recovery_tokens,users CASCADE");
  http.send(HttpRequest.newBuilder(api("/api/v1/messages")).DELETE().build(),HttpResponse.BodyHandlers.discarding());
 }
 URI api(String path) { return URI.create("http://"+SINK.getHost()+":"+SINK.getMappedPort(8025)+path); }
 int received() throws Exception {
  return json.readTree(http.send(HttpRequest.newBuilder(api("/api/v1/messages")).GET().build(),HttpResponse.BodyHandlers.ofString()).body()).get("total").asInt();
 }
 String status() {return jdbc.queryForObject("SELECT status FROM email_outbox ORDER BY created_at DESC LIMIT 1",String.class);}
 User register() {
  String name="outbox-"+UUID.randomUUID();
  return userService.createUser(new User(name,name+"@example.invalid",UUID.randomUUID().toString()));
 }
 void ready() {jdbc.update("UPDATE email_outbox SET next_attempt_at=clock_timestamp() WHERE status='PENDING'");}
 void awaitRecovery() {
  await().atMost(Duration.ofSeconds(5)).untilAsserted(()->assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE event_type='RECOVERY'",Integer.class)).isEqualTo(1));
 }
 @Test void trustedDisabledWorkerPermitsResendAndPendingEmailChange() {
  User resend=register();
  verification.request(resend.getUsername(),false,null,"trusted-resend");
  User change=register();
  verification.request(change.getUsername(),true,"pending-"+UUID.randomUUID()+"@example.invalid","trusted-change");
  assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox",Integer.class)).isEqualTo(4);
  assertThat(jdbc.queryForObject("SELECT count(*) FROM email_verification_tokens",Integer.class)).isEqualTo(2);
  assertThat(jdbc.queryForObject("SELECT changes_email FROM email_verification_tokens WHERE user_id=?",Boolean.class,change.getId())).isTrue();
 }
 @Test void registrationCommitsBeforeMailpitDeliveryAndHasStableIdentity() throws Exception {
  User u=register();
  assertThat(received()).isZero();assertThat(status()).isEqualTo("PENDING");
  assertThat(jdbc.queryForObject("SELECT count(*) FROM email_verification_tokens WHERE user_id=?",Integer.class,u.getId())).isEqualTo(1);
  worker.processOne();assertThat(status()).isEqualTo("DELIVERED");assertThat(received()).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT encrypted_payload IS NULL FROM email_outbox",Boolean.class)).isTrue();
  assertThat(worker.processOne()).isFalse();
 }
 @Test void rollbackAndUncommittedClaimNeverSend() throws Exception {
  new TransactionTemplate(manager).executeWithoutResult(tx->{
   register();
   assertThatThrownBy(worker::processOne).isInstanceOf(IllegalStateException.class);
   tx.setRollbackOnly();
  });
  assertThat(jdbc.queryForObject("SELECT count(*) FROM users",Integer.class)).isZero();
  assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox",Integer.class)).isZero();
  assertThat(jdbc.queryForObject("SELECT count(*) FROM email_verification_tokens",Integer.class)).isZero();
  assertThat(received()).isZero();
 }
 @Test void startupAndEveryMutationEntryRejectWrongKeyBeforeClaimOrSmtp() throws Exception {
  String reference=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(KEY)));
  var validEmpty=new EmailOutboxWorker(jdbc,manager,new EmailOutbox(jdbc,KEY,reference),delivery,
      new io.micrometer.core.instrument.simple.SimpleMeterRegistry(),true);
  assertThat(validEmpty.processOne()).isFalse();
  String wrong=Base64.getEncoder().encodeToString(new java.security.SecureRandom().generateSeed(32));
  assertThatThrownBy(()->new EmailOutboxWorker(jdbc,manager,new EmailOutbox(jdbc,wrong,reference),delivery,
      new io.micrometer.core.instrument.simple.SimpleMeterRegistry(),true)).isInstanceOf(IllegalStateException.class);
  register();
  assertThatThrownBy(()->new EmailOutbox(jdbc,KEY,""))
      .isInstanceOf(IllegalStateException.class).hasMessage("Email key identity reference unavailable");
  String before=jdbc.queryForObject("SELECT jsonb_agg(to_jsonb(e) ORDER BY id)::text FROM email_outbox e",String.class);
  for(String candidate:List.of("", "malformed", wrong)){
   assertThatThrownBy(()->new EmailOutboxWorker(jdbc,manager,new EmailOutbox(jdbc,candidate,reference),delivery,
       new io.micrometer.core.instrument.simple.SimpleMeterRegistry(),true)).isInstanceOf(IllegalStateException.class);
   assertThatThrownBy(()->new EmailOutboxWorker(jdbc,manager,new EmailOutbox(jdbc,candidate,reference),delivery,
       new io.micrometer.core.instrument.simple.SimpleMeterRegistry(),false)).isInstanceOf(IllegalStateException.class);
   assertThat(jdbc.queryForObject("SELECT jsonb_agg(to_jsonb(e) ORDER BY id)::text FROM email_outbox e",String.class).equals(before)).isTrue();
   assertThat(received()).isZero();
  }
  String cipher=jdbc.queryForObject("SELECT encrypted_payload FROM email_outbox",String.class);
  jdbc.update("UPDATE email_outbox SET encrypted_payload='corrupted'");
  String corrupt=jdbc.queryForObject("SELECT jsonb_agg(to_jsonb(e) ORDER BY id)::text FROM email_outbox e",String.class);
  assertThatThrownBy(()->new EmailOutboxWorker(jdbc,manager,new EmailOutbox(jdbc,KEY,reference),delivery,
      new io.micrometer.core.instrument.simple.SimpleMeterRegistry(),true)).isInstanceOf(IllegalStateException.class);
  assertThat(jdbc.queryForObject("SELECT jsonb_agg(to_jsonb(e) ORDER BY id)::text FROM email_outbox e",String.class).equals(corrupt)).isTrue();
  jdbc.update("UPDATE email_outbox SET encrypted_payload=?",cipher);
  var valid=new EmailOutboxWorker(jdbc,manager,new EmailOutbox(jdbc,KEY,reference),delivery,
      new io.micrometer.core.instrument.simple.SimpleMeterRegistry(),true);
  assertThat(valid.processOne()).isTrue();assertThat(received()).isEqualTo(1);
 }
 @Test void permanentTlsConfigurationFailureDoesNotScheduleRetry() throws Exception {
  Properties original=new Properties();original.putAll(sender.getJavaMailProperties());
  try(var fixture=new EmailSmtpReadinessIntegrationTest.Receiver()){
   sender.setHost("127.0.0.1");sender.setPort(fixture.port());
   sender.getJavaMailProperties().setProperty("mail.smtp.starttls.enable","true");
   sender.getJavaMailProperties().setProperty("mail.smtp.starttls.required","true");
   register();worker.processOne();
   assertThat(status()).isEqualTo("DEAD");
   assertThat(fixture.attempts.get()).isZero();
  } finally {
   sender.getJavaMailProperties().clear();sender.getJavaMailProperties().putAll(original);
  }
 }
 @Test void databaseRejectsPartialOrUnexpectedLease() {
  register();
  assertThatThrownBy(()->jdbc.update("UPDATE email_outbox SET lease_id=?",UUID.randomUUID()))
      .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
  assertThatThrownBy(()->jdbc.update("UPDATE email_outbox SET locked_until=clock_timestamp()"))
      .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
  assertThat(status()).isEqualTo("PENDING");
 }
 @Test void independentWorkerCannotSeeUncommittedEmail() throws Exception {
  try(var executor=Executors.newSingleThreadExecutor()) {
   new TransactionTemplate(manager).executeWithoutResult(tx->{
    register();
    try {assertThat(executor.submit(worker::processOne).get(5,TimeUnit.SECONDS)).isFalse();}
    catch(Exception failure){throw new IllegalStateException("Commit boundary probe failed");}
   });
   assertThat(received()).isZero();
   assertThat(worker.processOne()).isTrue();
   assertThat(received()).isEqualTo(1);
  }
 }
 @Test void terminalPayloadExpiresEvenWithDeliveryDisabled() throws Exception {
  register();
  jdbc.update("UPDATE email_outbox SET status='DEAD',created_at=clock_timestamp()-interval '2 hours',expires_at=clock_timestamp()-interval '1 second'");
  worker.expire();
  assertThat(status()).isEqualTo("DEAD");
  assertThat(jdbc.queryForObject("SELECT encrypted_payload IS NULL FROM email_outbox",Boolean.class)).isTrue();
  assertThat(received()).isZero();
 }
 @Test void concurrentClaimAndCrashLeaseRecovery() throws Exception {
  register();
  try(var pool=Executors.newFixedThreadPool(2)) {
   var gate=new CountDownLatch(1);
   Callable<EmailOutboxWorker.Event> claim=()->{gate.await();return worker.claim();};
   var a=pool.submit(claim);var b=pool.submit(claim);gate.countDown();
   var first=a.get(5,TimeUnit.SECONDS);var second=b.get(5,TimeUnit.SECONDS);
   assertThat((first==null)!=(second==null)).isTrue();
   var old=first==null?second:first;
   jdbc.update("UPDATE email_outbox SET locked_until=clock_timestamp()-interval '1 second'");
   var recovered=worker.claim();assertThat(recovered).isNotNull();
   worker.deliver(old);assertThat(received()).isZero(); // fenced old lease
   worker.deliver(recovered);assertThat(received()).isEqualTo(1);assertThat(status()).isEqualTo("DELIVERED");
  }
 }
 @Test void unavailableSmtpRetriesWithoutInvalidatingToken() throws Exception {
  register();
  String digest=jdbc.queryForObject("SELECT digest FROM email_verification_tokens",String.class);
  try(var port=new java.net.ServerSocket(0,1,java.net.InetAddress.getLoopbackAddress())){
   int closed=port.getLocalPort();port.close();sender.setHost("127.0.0.1");sender.setPort(closed);
   worker.processOne();assertThat(status()).isEqualTo("PENDING");
  }
  assertThat(jdbc.queryForObject("SELECT digest=? FROM email_verification_tokens",Boolean.class,digest)).isTrue();
  sender.setHost(SINK.getHost());sender.setPort(SINK.getMappedPort(1025));ready();worker.processOne();
  assertThat(received()).isEqualTo(1);assertThat(status()).isEqualTo("DELIVERED");
 }
 @Test void smtp451And550AreClassifiedAndBudgetIsBounded() throws Exception {
  try(var fixture=new EmailSmtpReadinessIntegrationTest.Receiver()){
   sender.setHost("127.0.0.1");sender.setPort(fixture.port());
   fixture.mode=451;register();
   for(int attempt=1;attempt<=10;attempt++){
    ready();worker.processOne();
    assertThat(jdbc.queryForObject("SELECT attempts FROM email_outbox",Integer.class)).isEqualTo(attempt);
    assertThat(status()).isEqualTo(attempt==10?"DEAD":"PENDING");
    if(attempt<10) assertThat(jdbc.queryForObject("SELECT next_attempt_at>clock_timestamp() FROM email_outbox",Boolean.class)).isTrue();
   }
   assertThat(fixture.attempts.get()).isEqualTo(10);
   assertThat(worker.processOne()).isFalse();
   assertThat(jdbc.queryForObject("SELECT attempts FROM email_outbox",Integer.class)).isEqualTo(10);
   jdbc.execute("TRUNCATE email_outbox,email_verification_tokens,password_recovery_tokens,users CASCADE");
   fixture.mode=550;register();worker.processOne();assertThat(status()).isEqualTo("DEAD");
   assertThat(jdbc.queryForObject("SELECT attempts FROM email_outbox",Integer.class)).isEqualTo(1);
  }
 }
 @Test void timeoutAfterAcceptanceAllowsDuplicateButKeepsSameValidTokenAndMessageId() throws Exception {
  User u=register();
  try(var fixture=new EmailSmtpReadinessIntegrationTest.Receiver()){
   sender.setHost("127.0.0.1");sender.setPort(fixture.port());
   fixture.suppressConfirmation=true;fixture.confirmationPermit=new CountDownLatch(1);
   try {worker.processOne();} finally {fixture.suppressConfirmation=false;fixture.confirmationPermit.countDown();}
   assertThat(status()).isEqualTo("PENDING");
   String first=fixture.messages.poll(5,TimeUnit.SECONDS);assertThat(first!=null).isTrue();
   ready();worker.processOne();
   String second=fixture.messages.poll(5,TimeUnit.SECONDS);assertThat(second!=null).isTrue();
   var session=jakarta.mail.Session.getInstance(new Properties());
   var m1=new jakarta.mail.internet.MimeMessage(session,new java.io.ByteArrayInputStream(first.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
   var m2=new jakarta.mail.internet.MimeMessage(session,new java.io.ByteArrayInputStream(second.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
   assertThat(m1.getMessageID().equals(m2.getMessageID())).isTrue();
   String body=m2.getContent().toString().trim();String token=body.substring(body.lastIndexOf('#')+1);
   String body1=m1.getContent().toString().trim();
   assertThat(body1.substring(body1.lastIndexOf('#')+1).equals(token)).isTrue();
   verification.confirm(token,"confirm",null);
   assertThat(users.findById(u.getId()).orElseThrow().isEmailVerified()).isTrue();
   assertThatThrownBy(()->verification.confirm(token,"replay",null)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
   assertThat(jdbc.queryForObject("SELECT count(*) FROM users",Integer.class)).isEqualTo(1);
  }
 }
 @Test void expiredTokenIsNeverSentAndPayloadIsScrubbed() throws Exception {
  register();jdbc.update("UPDATE email_verification_tokens SET expires_at=clock_timestamp()-interval '1 second'");
  worker.processOne();assertThat(status()).isEqualTo("EXPIRED");assertThat(received()).isZero();
  assertThat(jdbc.queryForObject("SELECT encrypted_payload IS NULL FROM email_outbox",Boolean.class)).isTrue();
 }
 @Test void recoveryIsAtomicRetriesSameTokenAndResetsOnlyOnce() throws Exception {
  User u=register();worker.processOne();
  jdbc.update("UPDATE users SET email_verified=true WHERE id=?",u.getId());
  recovery.request(u.getEmail(),"recovery");awaitRecovery();
  String digest=jdbc.queryForObject("SELECT digest FROM password_recovery_tokens",String.class);
  try(var fixture=new EmailSmtpReadinessIntegrationTest.Receiver()){
   sender.setHost("127.0.0.1");sender.setPort(fixture.port());fixture.mode=451;
   worker.processOne();assertThat(status()).isEqualTo("PENDING");
   assertThat(jdbc.queryForObject("SELECT digest=? FROM password_recovery_tokens",Boolean.class,digest)).isTrue();
   fixture.mode=250;ready();worker.processOne();
   String raw=fixture.messages.poll(5,TimeUnit.SECONDS);assertThat(raw!=null).isTrue();
   var m=new jakarta.mail.internet.MimeMessage(jakarta.mail.Session.getInstance(new Properties()),new java.io.ByteArrayInputStream(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
   String body=m.getContent().toString().trim();String token=body.substring(body.lastIndexOf('#')+1);
   String password=UUID.randomUUID().toString();recovery.reset(token,password,password,"reset");
   assertThatThrownBy(()->recovery.reset(token,password,password,"again")).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
   assertThat(users.findById(u.getId()).orElseThrow().getTokenVersion()).isEqualTo(u.getTokenVersion()+1);
  }
 }
 @Test void recoveryEnqueueFailureRollsBackTokenAndCanBeRequestedAgain() {
  User u=register();worker.processOne();
  jdbc.update("UPDATE users SET email_verified=true WHERE id=?",u.getId());
  EmailOutbox spy=org.springframework.test.util.AopTestUtils.getUltimateTargetObject(outbox);
  org.mockito.Mockito.doThrow(new IllegalStateException("Synthetic persistence failure"))
      .when(spy).sendRecovery(org.mockito.ArgumentMatchers.eq(u.getEmail()),org.mockito.ArgumentMatchers.anyString());
  assertThatThrownBy(() -> recovery.request(u.getEmail(),"enqueue-failure"))
    .isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(503));
  await().atMost(Duration.ofSeconds(5)).untilAsserted(()->org.mockito.Mockito.verify(spy)
      .sendRecovery(org.mockito.ArgumentMatchers.eq(u.getEmail()),org.mockito.ArgumentMatchers.anyString()));
  assertThat(jdbc.queryForObject("SELECT count(*) FROM password_recovery_tokens",Integer.class)).isZero();
  assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE event_type='RECOVERY'",Integer.class)).isZero();
  org.mockito.Mockito.doCallRealMethod().when(spy)
      .sendRecovery(org.mockito.ArgumentMatchers.eq(u.getEmail()),org.mockito.ArgumentMatchers.anyString());
  recovery.request(u.getEmail(),"enqueue-recovered");awaitRecovery();
  assertThat(jdbc.queryForObject("SELECT count(*) FROM password_recovery_tokens",Integer.class)).isEqualTo(1);
 }
 @Test void missingOrMalformedAdmissionKeyFailsUniformlyWithoutPersistingRecovery() {
  User u=register();
  jdbc.update("UPDATE users SET email_verified=true WHERE id=?",u.getId());
  for(String key:List.of("", "invalid-base64", Base64.getEncoder().encodeToString(new byte[16]))){
   assertThatThrownBy(()->new EmailOutbox(jdbc,key,SyntheticEmailKeys.fingerprint(KEY)))
       .isInstanceOf(IllegalStateException.class);
  }
  assertThat(jdbc.queryForObject("SELECT count(*) FROM password_recovery_tokens",Integer.class)).isZero();
  assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE event_type='RECOVERY'",Integer.class)).isZero();
 }
 @Test void explicitRepeatedRecoveryReplacesTokenAndOnlyCurrentEventCanBeDelivered() throws Exception {
  User u=register();worker.processOne();
  jdbc.update("UPDATE users SET email_verified=true WHERE id=?",u.getId());
  recovery.request(u.getEmail(),"repeat-first");
  String first=jdbc.queryForObject("SELECT digest FROM password_recovery_tokens",String.class);
  recovery.request(u.getEmail(),"repeat-second");
  assertThat(jdbc.queryForObject("SELECT digest<>? FROM password_recovery_tokens",Boolean.class,first)).isTrue();
  assertThat(jdbc.queryForObject("SELECT count(*) FROM password_recovery_tokens",Integer.class)).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE event_type='RECOVERY'",Integer.class)).isEqualTo(2);
  int before=received();worker.processOne();worker.processOne();worker.processOne();
  assertThat(received()).isEqualTo(before+1);
  assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE event_type='RECOVERY' AND status='EXPIRED'",Integer.class)).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE event_type='RECOVERY' AND status='DELIVERED'",Integer.class)).isEqualTo(1);
 }
 @Test void cipherCannotBeMovedBetweenEventsAndIdempotentEnqueueDoesNotDuplicate() {
  User u=register();
  var event=worker.claim();
  // Testing API returns no secret-bearing toString.
  assertThat(event.toString()).doesNotContain(event.ciphertext());
  String[] material=org.springframework.test.util.ReflectionTestUtils.invokeMethod(outbox,"decrypt",event.id(),event.ciphertext());
  assertThatThrownBy(()->org.springframework.test.util.ReflectionTestUtils.invokeMethod(
      outbox,"decrypt",UUID.randomUUID(),event.ciphertext())).isInstanceOf(IllegalStateException.class);
  new TransactionTemplate(manager).executeWithoutResult(tx->outbox.send(material[0],material[1]));
  assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE user_id=?",Integer.class,u.getId())).isEqualTo(1);

 }
 @Autowired TaskSharingService sharing;
 @Autowired com.eva.evagita.repository.TaskRepository taskRepository;
 long invitationFixture() {
  User owner=register(),recipient=register();
  jdbc.update("UPDATE users SET email_verified=true WHERE id=?",recipient.getId());
  jdbc.update("UPDATE email_outbox SET status='EXPIRED',encrypted_payload=NULL");
  var task=new com.eva.evagita.model.Task();task.setTitle("Synthetic invitation");task.setUser(owner);
  task=taskRepository.saveAndFlush(task);
  sharing.invite(task.getId(),recipient.getEmail(),owner);
  return task.getId();
 }
 @Test void taskInvitationIsEncryptedAndDeliveredWithoutAccessToken() throws Exception {
  invitationFixture();
  assertThat(jdbc.queryForObject("SELECT event_type FROM email_outbox WHERE status='PENDING'",String.class)).isEqualTo("TASK_INVITATION");
  assertThat(jdbc.queryForObject("SELECT length(delivery_digest) FROM task_invitations",Integer.class)).isEqualTo(64);
  try(var receiver=new EmailSmtpReadinessIntegrationTest.Receiver()) {
   sender.setHost("127.0.0.1");sender.setPort(receiver.port());
   assertThat(worker.processOne()).isTrue();
   String raw=receiver.messages.poll(5,TimeUnit.SECONDS);assertThat(raw!=null).isTrue();
   var mime=new jakarta.mail.internet.MimeMessage(jakarta.mail.Session.getInstance(new Properties()),new java.io.ByteArrayInputStream(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
   String body=mime.getContent().toString();
   assertThat(mime.getSubject()).isEqualTo("Приглашение к задаче EvaGita");
   assertThat(body.contains("https://evagita.ru/tasks")).isTrue();assertThat(body.contains("#")).isFalse();
   assertThat(jdbc.queryForObject("SELECT status FROM email_outbox WHERE event_type='TASK_INVITATION'",String.class)).isEqualTo("DELIVERED");
   assertThat(jdbc.queryForObject("SELECT encrypted_payload IS NULL FROM email_outbox WHERE event_type='TASK_INVITATION'",Boolean.class)).isTrue();
  }
 }
 @Test void revokedInvitationIsScrubbedWithoutSmtp() throws Exception {
  invitationFixture();jdbc.update("UPDATE task_invitations SET state='REVOKED'");
  worker.processOne();assertThat(received()).isZero();
  assertThat(jdbc.queryForObject("SELECT status FROM email_outbox WHERE event_type='TASK_INVITATION'",String.class)).isEqualTo("EXPIRED");
  assertThat(jdbc.queryForObject("SELECT encrypted_payload IS NULL FROM email_outbox WHERE event_type='TASK_INVITATION'",Boolean.class)).isTrue();
 }
 @Test void invitationRetriesSameEventAndSupersededRequestsNeverSend() throws Exception {
  long taskId=invitationFixture();
  UUID original=jdbc.queryForObject("SELECT id FROM email_outbox WHERE event_type='TASK_INVITATION'",UUID.class);
  try(var receiver=new EmailSmtpReadinessIntegrationTest.Receiver()) {
   sender.setHost("127.0.0.1");sender.setPort(receiver.port());receiver.mode=451;
   worker.processOne();
   assertThat(jdbc.queryForObject("SELECT status FROM email_outbox WHERE id=?",String.class,original)).isEqualTo("PENDING");
   receiver.mode=250;ready();worker.processOne();
   assertThat(receiver.messages.poll(5,TimeUnit.SECONDS)!=null).isTrue();
   assertThat(jdbc.queryForObject("SELECT attempts FROM email_outbox WHERE id=?",Integer.class,original)).isEqualTo(2);
  }
  sender.setHost(SINK.getHost());sender.setPort(SINK.getMappedPort(1025));
  User owner=users.findById(taskRepository.findById(taskId).orElseThrow().getUser().getId()).orElseThrow();
  String email=jdbc.queryForObject("SELECT email FROM task_invitations WHERE task_id=?",String.class,taskId);
  sharing.invite(taskId,email,owner);sharing.invite(taskId,email,owner);
  int before=received();while(worker.processOne()) { }
  assertThat(received()).isEqualTo(before+1);
  assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE event_type='TASK_INVITATION' AND status='EXPIRED'",Integer.class)).isEqualTo(1);
 }

 @Test void revocationNoticeUsesEncryptedQueueAndDeliversWithoutCredentials() throws Exception {
  long taskId=invitationFixture();
  User owner=users.findById(taskRepository.findById(taskId).orElseThrow().getUser().getId()).orElseThrow();
  UUID id=jdbc.queryForObject("SELECT id FROM task_invitations WHERE task_id=?",UUID.class,taskId);
  sharing.revoke(taskId,id,owner,true);
  assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE event_type='TASK_REVOKED' AND encrypted_payload IS NOT NULL",Integer.class)).isEqualTo(1);
  try(var receiver=new EmailSmtpReadinessIntegrationTest.Receiver()) {
   sender.setHost("127.0.0.1");sender.setPort(receiver.port());
   while(worker.processOne()) { }
   String raw=receiver.messages.poll(5,TimeUnit.SECONDS);assertThat(raw).isNotNull();
   var mime=new jakarta.mail.internet.MimeMessage(jakarta.mail.Session.getInstance(new Properties()),new java.io.ByteArrayInputStream(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
   assertThat(mime.getSubject()).isEqualTo("Доступ к задаче EvaGita отозван");
   assertThat(mime.getContent().toString()).contains("https://evagita.ru/tasks").doesNotContain("#");
   assertThat(receiver.messages.poll()).isNull();
   assertThat(jdbc.queryForObject("SELECT status FROM email_outbox WHERE event_type='TASK_REVOKED'",String.class)).isEqualTo("DELIVERED");
   assertThat(jdbc.queryForObject("SELECT encrypted_payload IS NULL FROM email_outbox WHERE event_type='TASK_REVOKED'",Boolean.class)).isTrue();
  }
 }

}
