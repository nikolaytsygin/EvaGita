package com.eva.evagita.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.*;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import com.eva.evagita.repository.UserRepository;
import com.eva.evagita.security.PasswordHashService;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

class RecoveryCrashIntegrationTest {
 @TempDir Path files;
 @Test void hardProcessCrashesAndFreshProcessRecoveryRespectCommitBoundary()throws Exception{
  try(var pg=new PostgreSQLContainer<>("postgres:17").withPassword(UUID.randomUUID().toString());var smtp=new GenericContainer<>("axllent/mailpit:v1.27.8").withExposedPorts(1025,8025)){
   pg.start();smtp.start();
   var ds=new DriverManagerDataSource(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword());
   JdbcTemplate j=new JdbcTemplate(ds);
   Flyway.configure().dataSource(ds).load().migrate();
   String key=Base64.getEncoder().encodeToString(new java.security.SecureRandom().generateSeed(32));
   for(String flow:List.of("recovery","registration")) for(String mode:List.of("normal","before","after","rollback","duplicate","claim-crash","smtp-crash")){
    j.execute("TRUNCATE email_outbox,email_verification_tokens,password_recovery_tokens,users CASCADE");
    if(flow.equals("recovery")) j.update("INSERT INTO users(username,email,password,created_at,email_verified) VALUES('crash','crash@example.invalid',?,clock_timestamp(),true)",
       new BCryptPasswordEncoder().encode(UUID.randomUUID().toString()));
    Properties properties=new Properties();properties.setProperty("flow",flow);properties.setProperty("url",pg.getJdbcUrl());properties.setProperty("user",pg.getUsername());properties.setProperty("password",pg.getPassword());
    properties.setProperty("key",key);properties.setProperty("key.sha256",java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(key))));properties.setProperty("smtp.host",smtp.getHost());properties.setProperty("smtp.port",smtp.getMappedPort(1025).toString());
    Path config=files.resolve("config-"+flow+"-"+mode);Files.createFile(config,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
    try(var out=Files.newBufferedWriter(config)){properties.store(out,"synthetic disposable fixture");}
    boolean workerCrash=mode.endsWith("-crash");
    int exit=child(workerCrash?"normal":mode,config,key,pg.getPassword());
    assertThat(exit).isEqualTo(switch(mode){case "before"->21;case "after"->23;default->0;});
    boolean committed=!mode.equals("before")&&!mode.equals("rollback");
    String tokenTable=flow.equals("recovery")?"password_recovery_tokens":"email_verification_tokens";
    assertThat(j.queryForObject("SELECT count(*) FROM "+tokenTable,Integer.class)).isEqualTo(committed?1:0);
    assertThat(j.queryForObject("SELECT count(*) FROM email_outbox",Integer.class)).isEqualTo(committed?1:0);
    String identity=committed?j.queryForObject("SELECT id::text||token_digest FROM email_outbox",String.class):"";
    int before=count(smtp);
    if(workerCrash){
      assertThat(child(mode,config,key,pg.getPassword())).isEqualTo(mode.equals("claim-crash")?24:25);
      assertThat(j.queryForObject("SELECT status FROM email_outbox",String.class)).isEqualTo("PROCESSING");
      assertThat(j.queryForObject("SELECT attempts FROM email_outbox",Integer.class)).isEqualTo(1);
      assertThat(count(smtp)).isEqualTo(before+(mode.equals("smtp-crash")?1:0));
      j.update("UPDATE email_outbox SET locked_until=clock_timestamp()-interval '1 second'");
    }
    assertThat(child("dispatch",config,key,pg.getPassword())).isZero();
    assertThat(count(smtp)).isEqualTo(before+(committed?1:0)+(mode.equals("smtp-crash")?1:0));
    assertThat(child("dispatch",config,key,pg.getPassword())).isZero();
    assertThat(count(smtp)).isEqualTo(before+(committed?1:0)+(mode.equals("smtp-crash")?1:0));
    if(committed){
      assertThat(j.queryForObject("SELECT status FROM email_outbox",String.class)).isEqualTo("DELIVERED");
      assertThat(j.queryForObject("SELECT id::text||token_digest FROM email_outbox",String.class)).isEqualTo(identity);
    }
    assertThat(j.queryForObject("SELECT count(*) FROM users",Integer.class)).isEqualTo(flow.equals("recovery")||committed?1:0);
    if(committed){
      assertThat(j.queryForObject("SELECT attempts FROM email_outbox",Integer.class)).isEqualTo(workerCrash?2:1);
      if(mode.equals("smtp-crash")) assertStableMessageId(smtp,j.queryForObject("SELECT id::text FROM email_outbox",String.class));
    }
    System.out.println("BATCH27 "+flow+" crash "+mode+" PASS: fresh JVM dispatch, token/event atomic, no repeat business effect");
   }
  }
 }
 int child(String mode,Path config,String key,String password)throws Exception{
  Path output=files.resolve("output-"+UUID.randomUUID());
  Files.createFile(output,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
  Process p=new ProcessBuilder("java","-cp",System.getProperty("surefire.test.class.path",System.getProperty("java.class.path")),
      Probe.class.getName(),mode,config.toString()).redirectErrorStream(true).redirectOutput(output.toFile()).start();
  if(!p.waitFor(40,TimeUnit.SECONDS)){p.destroyForcibly();throw new IllegalStateException("Crash fixture timeout");}
  String text=Files.readString(output);
  assertThat(text.contains(key)||text.contains(password)).isFalse();
  return p.exitValue();
 }
 int count(GenericContainer<?> smtp)throws Exception{
  var r=java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(
      java.net.URI.create("http://"+smtp.getHost()+":"+smtp.getMappedPort(8025)+"/api/v1/messages")).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());
  return new com.fasterxml.jackson.databind.ObjectMapper().readTree(r.body()).get("total").asInt();
 }
 void assertStableMessageId(GenericContainer<?> smtp,String eventId)throws Exception{
  var client=java.net.http.HttpClient.newHttpClient();
  String base="http://"+smtp.getHost()+":"+smtp.getMappedPort(8025);
  var json=new com.fasterxml.jackson.databind.ObjectMapper().readTree(client.send(java.net.http.HttpRequest.newBuilder(
    java.net.URI.create(base+"/api/v1/messages")).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString()).body());
  int matching=0;
  for(var message:json.get("messages")){
    String raw=client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+"/api/v1/message/"+message.get("ID").asText()+"/raw"))
      .GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString()).body();
    if(raw.contains("Message-ID: <"+eventId+"@evagita.ru>"))matching++;
  }
  assertThat(matching).isEqualTo(2);
 }
 public static class Probe {
  public static void main(String[] args){
   try{
    Properties p=new Properties();try(var in=Files.newBufferedReader(RecoveryValidation.privateFile(Path.of(args[1])))){p.load(in);}
    var ds=new DriverManagerDataSource(p.getProperty("url"),p.getProperty("user"),p.getProperty("password"));
    var jdbc=new JdbcTemplate(ds);String key=p.getProperty("key");
    if(List.of("dispatch","claim-crash","smtp-crash").contains(args[0])){
     var sender=new org.springframework.mail.javamail.JavaMailSenderImpl();
     sender.setHost(p.getProperty("smtp.host"));sender.setPort(Integer.parseInt(p.getProperty("smtp.port")));
     var beans=new org.springframework.beans.factory.support.StaticListableBeanFactory();beans.addBean("sender",sender);
     var mail=new EmailVerificationMail(beans.getBeanProvider(org.springframework.mail.javamail.JavaMailSender.class),
        "sender@example.invalid","EvaGita","https://evagita.ru") {
       @Override public void deliver(String type,String address,String token,UUID id){
         super.deliver(type,address,token,id);
         if(args[0].equals("smtp-crash"))Runtime.getRuntime().halt(25);
       }
     };
     var worker=new EmailOutboxWorker(jdbc,new DataSourceTransactionManager(ds),new EmailOutbox(jdbc,key,p.getProperty("key.sha256")),mail,
        new io.micrometer.core.instrument.simple.SimpleMeterRegistry(),true);
     if(args[0].equals("claim-crash")){
       if(worker.claim()==null)System.exit(97);
       Runtime.getRuntime().halt(24);
     }
     worker.processOne();
     return;
    }
    var factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(ds);
    factory.setPackagesToScan("com.eva.evagita.model");factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
    factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate",
       "hibernate.physical_naming_strategy","org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
    factory.afterPropertiesSet();
    var manager=new JpaTransactionManager(factory.getObject());manager.setDataSource(ds);manager.afterPropertiesSet();
    var repo=new JpaRepositoryFactory(SharedEntityManagerCreator.createSharedEntityManager(factory.getObject())).getRepository(UserRepository.class);
    EmailOutbox outbox=new EmailOutbox(jdbc,key,p.getProperty("key.sha256")){
      void boundary(){
       if(args[0].equals("before"))Runtime.getRuntime().halt(21);
       org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
         new org.springframework.transaction.support.TransactionSynchronization(){
          @Override public void afterCommit(){
           if(args[0].equals("after"))Runtime.getRuntime().halt(23);
          }
         });
      }
      @Override public void sendRecovery(String email,String token){
       super.sendRecovery(email,token);
       if(args[0].equals("duplicate"))super.sendRecovery(email,token);
       boundary();
      }
      @Override public void send(String email,String token){
       super.send(email,token);
       if(args[0].equals("duplicate"))super.send(email,token);
       boundary();
      }
    };
    var passwords=new PasswordHashService(new BCryptPasswordEncoder());
    var rate=new EmailVerificationRateLimiter();
    var recovery=new PasswordRecoveryService(repo,jdbc,passwords,outbox,rate,manager);
    var verification=new EmailVerificationService(repo,jdbc,outbox,rate,1800);
    var registration=new UserServiceImpl(repo,passwords,verification);
    new org.springframework.transaction.support.TransactionTemplate(manager).executeWithoutResult(status->{
      if(p.getProperty("flow").equals("registration")){
        var user=new com.eva.evagita.model.User();
        user.setUsername("crash");user.setEmail("crash@example.invalid");user.setPassword("synthetic password");
        registration.createUser(user);
      }else recovery.request("crash@example.invalid","fixture");
      if(args[0].equals("rollback"))status.setRollbackOnly();
    });
    factory.destroy();
   }catch(Exception failure){
    System.err.println("FAIL isolated crash probe; values redacted");System.exit(99);
   }
  }
 }
}
