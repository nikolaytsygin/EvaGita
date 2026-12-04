package com.eva.evagita.controller;

import com.eva.evagita.config.FlywayPostgresTestConfiguration;
import com.eva.evagita.model.*;
import com.eva.evagita.repository.*;
import com.eva.evagita.security.JwtService;
import com.eva.evagita.service.TaskSharingService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.main.allow-bean-definition-overriding=true","spring.flyway.enabled=true","spring.jpa.hibernate.ddl-auto=validate","outbox.dispatch-enabled=false"})
@Import(TaskSharingIntegrationTest.NoRabbit.class)
@Transactional
class TaskSharingIntegrationTest extends FlywayPostgresTestConfiguration {
    @TestConfiguration(proxyBeanMethods=false) static class NoRabbit {
        @Bean com.eva.evagita.service.OutboxService transactionalOutbox(
                com.eva.evagita.repository.OutboxEventRepository repository, com.fasterxml.jackson.databind.ObjectMapper mapper) {
            return new com.eva.evagita.service.OutboxService(repository,mapper);
        }
        @Bean(name="rabbitListenerContainerFactory") SimpleRabbitListenerContainerFactory factory(ConnectionFactory c,JacksonJsonMessageConverter converter){
            var f=new SimpleRabbitListenerContainerFactory();f.setConnectionFactory(c);f.setMessageConverter(converter);f.setAutoStartup(false);return f;
        }
    }
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired TaskRepository tasks;
    @Autowired JwtService jwt;
    @Autowired JdbcTemplate jdbc;
    MockMvc mvc; User owner,member,stranger; Task task;
    @BeforeEach void setup(){
        mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String s=UUID.randomUUID().toString(); owner=user("owner"+s,true);member=user("member"+s,true);stranger=user("stranger"+s,true);
        task=new Task();task.setTitle("Private task");task.setDescription("Owner description");task.setUser(owner);
        task.setLocationUrl("https://maps.example.test/place");task.setVideoConferenceUrl("https://example.test/meeting");task.setFileUrl("https://example.test/file");task=tasks.saveAndFlush(task);
    }
    User user(String name,boolean verified){var u=new User(name,name+"@example.test","synthetic-test-hash");u.setEmailVerified(verified);return users.saveAndFlush(u);}
    String token(User u){return "Bearer "+jwt.generateToken(u);}
    String base(){return "/api/task-sharing/tasks/"+task.getId();}
    ResultActions req(String method,String path,User u,String body) throws Exception {
        var b=switch(method){case "POST"->post(path);case "PUT"->put(path);case "PATCH"->patch(path);case "DELETE"->delete(path);default->get(path);};
        if(u!=null)b.header("Authorization",token(u));if(body!=null)b.contentType("application/json").content(body);return mvc.perform(b);
    }
    UUID invite() throws Exception {
        req("POST",base()+"/invitations",owner,"{\"email\":\""+member.getEmail().toUpperCase(Locale.ROOT)+"\"}").andExpect(status().isAccepted());
        return jdbc.queryForObject("SELECT id FROM task_invitations WHERE task_id=?",UUID.class,task.getId());
    }
    String acceptPath(UUID id){return "/api/task-sharing/invitations/"+id+"/accept";}
    void accept(UUID id) throws Exception {req("POST",acceptPath(id),member,null).andExpect(status().isNoContent());}
    @Test void pendingHasNoAccessAndOnlyRecipientCanAccept() throws Exception {
        UUID id=invite();
        req("GET","/api/task-sharing/tasks",member,null).andExpect(jsonPath("$.length()").value(0));
        req("GET","/api/task-sharing/invitations",member,null).andExpect(jsonPath("$[0].taskTitle").value("Private task"));
        req("POST",acceptPath(id),stranger,null).andExpect(status().isNotFound());
        req("PATCH",base()+"/status",member,"{\"status\":\"DONE\",\"taskVersion\":0}").andExpect(status().isNotFound());
        accept(id);accept(id);
        req("GET","/api/task-sharing/tasks",member,null).andExpect(jsonPath("$[0].description").value("Owner description"))
            .andExpect(jsonPath("$[0].locationUrl").value("https://maps.example.test/place")).andExpect(jsonPath("$[0].projectId").doesNotExist()).andExpect(jsonPath("$[0].tags").doesNotExist());
    }
    @Test void acceptedMemberCanOnlyChangeStatusAndStaleVersionConflicts() throws Exception {
        accept(invite());
        req("PATCH",base()+"/status",member,"{\"status\":\"DONE\",\"taskVersion\":0,\"title\":\"hacked\",\"fileUrl\":\"https://evil.test\"}").andExpect(status().isNoContent());
        Task actual=tasks.findById(task.getId()).orElseThrow();assertThat(actual.getTitle()).isEqualTo("Private task");
        assertThat(actual.getLocationUrl()).isEqualTo("https://maps.example.test/place");assertThat(actual.getFileUrl()).isEqualTo("https://example.test/file");assertThat(actual.getStatus()).isEqualTo(TaskStatus.DONE);assertThat(actual.getOverdueCycleVersion()).isEqualTo(1);
        tasks.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE aggregate_id=?",Integer.class,task.getId().toString())).isEqualTo(1);
        req("PATCH",base()+"/status",member,"{\"status\":\"TODO\",\"taskVersion\":0}").andExpect(status().isConflict());
        req("PUT","/api/tasks/"+task.getId(),member,"{\"title\":\"hacked\",\"taskVersion\":1}").andExpect(status().isNotFound());
        req("DELETE","/api/tasks/"+task.getId(),member,null).andExpect(status().isNotFound());
        req("GET","/api/tasks/"+task.getId(),member,null).andExpect(status().isNotFound());
        req("GET",base()+"/participants",member,null).andExpect(status().isNotFound());
        req("POST",base()+"/invitations",member,"{\"email\":\"friend@example.test\"}").andExpect(status().isNotFound());
    }
    @Test void ownerRevocationImmediatelyRemovesAccess() throws Exception {
        UUID id=invite();accept(id);
        req("DELETE",base()+"/participants/"+id,stranger,null).andExpect(status().isNotFound());
        req("DELETE",base()+"/participants/"+id,owner,null).andExpect(status().isNoContent());
        req("GET","/api/task-sharing/tasks",member,null).andExpect(jsonPath("$.length()").value(0));
        req("PATCH",base()+"/status",member,"{\"status\":\"DONE\",\"taskVersion\":0}").andExpect(status().isNotFound());
        req("POST",acceptPath(id),member,null).andExpect(status().isConflict());
    }
    @Test void expiryDeclineAndUnverifiedAccountsCannotGrantAccess() throws Exception {
        UUID id=invite();jdbc.update("UPDATE task_invitations SET created_at=now()-interval '8 days',expires_at=now()-interval '1 day' WHERE id=?",id);
        req("POST",acceptPath(id),member,null).andExpect(status().isConflict());
        id=invite();req("POST","/api/task-sharing/invitations/"+id+"/decline",member,null).andExpect(status().isNoContent());
        req("POST",acceptPath(id),member,null).andExpect(status().isConflict());
        member.setEmailVerified(false);users.saveAndFlush(member);id=invite();
        req("GET","/api/task-sharing/invitations",member,null).andExpect(jsonPath("$.length()").value(0));
        req("POST",acceptPath(id),member,null).andExpect(status().isNotFound());
    }
    @Test void invalidAddressesRejectedAndMissingAccountsNotDisclosed() throws Exception {
        req("POST",base()+"/invitations",owner,"{\"email\":\"bad\"}").andExpect(status().isBadRequest());
        req("POST",base()+"/invitations",owner,"{\"email\":\"missing@example.test\"}").andExpect(status().isAccepted()).andExpect(content().string(""));
        req("GET","/api/task-sharing/tasks",null,null).andExpect(status().isUnauthorized());
    }
    @Test void invitationCreatedWithTaskAndCascadesOnDelete() throws Exception {
        req("POST","/api/tasks",owner,"{\"title\":\"Shared at creation\",\"participantEmails\":[\""+member.getEmail()+"\"]}").andExpect(status().isCreated());
        Long id=jdbc.queryForObject("SELECT id FROM tasks WHERE title='Shared at creation' AND user_id=?",Long.class,owner.getId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM task_invitations WHERE task_id=?",Integer.class,id)).isEqualTo(1);
        req("DELETE","/api/tasks/"+id,owner,null).andExpect(status().isNoContent());tasks.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM task_invitations WHERE task_id=?",Integer.class,id)).isZero();
    }
    @Test
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void failedInvitationRollsBackNewTaskAndItsOutboxEvent() throws Exception {
        try {
            req("POST","/api/tasks",owner,"{\"title\":\"Must roll back\",\"participantEmails\":[\""+owner.getEmail()+"\"]}")
                .andExpect(status().isBadRequest());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM tasks WHERE user_id=? AND title='Must roll back'",Integer.class,owner.getId())).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE payload LIKE ?",Integer.class,"%Must roll back%")).isZero();
        } finally {
            tasks.deleteById(task.getId());
            users.deleteAllById(List.of(owner.getId(),member.getId(),stranger.getId()));
        }
    }

    @Test void ownerCanChooseRevocationNoticeAndRepeatedRequestsDoNotDuplicate() throws Exception {
        UUID id=invite(); accept(id);
        req("DELETE",base()+"/participants/"+id+"?notify=true",stranger,null).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE event_type='TASK_REVOKED'",Integer.class)).isZero();
        req("DELETE",base()+"/participants/"+id+"?notify=true",owner,null).andExpect(status().isNoContent());
        req("DELETE",base()+"/participants/"+id+"?notify=true",owner,null).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE event_type='TASK_REVOKED'",Integer.class)).isEqualTo(1);
        req("GET","/api/task-sharing/tasks",member,null).andExpect(jsonPath("$.length()").value(0));
    }
    @Test void uncheckedNoticeRevokesWithoutMailEvenOnRetry() throws Exception {
        UUID id=invite(); accept(id);
        req("DELETE",base()+"/participants/"+id+"?notify=false",owner,null).andExpect(status().isNoContent());
        req("DELETE",base()+"/participants/"+id+"?notify=true",owner,null).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE event_type='TASK_REVOKED'",Integer.class)).isZero();
        req("PATCH",base()+"/status",member,"{\"status\":\"DONE\",\"taskVersion\":0}").andExpect(status().isNotFound());
    }

    @Autowired TaskSharingService sharing;
    @Test
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void notificationAdmissionFailureRollsBackRevocation() throws Exception {
        UUID id=invite(); accept(id);
        jdbc.execute("ALTER TABLE email_outbox ADD CONSTRAINT test_revoke_admission CHECK(event_type <> 'TASK_REVOKED') NOT VALID");
        try {
            assertThatThrownBy(() -> sharing.revoke(task.getId(),id,owner,true)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(jdbc.queryForObject("SELECT state FROM task_invitations WHERE id=?",String.class,id)).isEqualTo("ACCEPTED");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE event_type='TASK_REVOKED'",Integer.class)).isZero();
        } finally {
            jdbc.execute("ALTER TABLE email_outbox DROP CONSTRAINT test_revoke_admission");
            tasks.deleteById(task.getId());
            users.deleteAllById(List.of(owner.getId(),member.getId(),stranger.getId()));
        }
    }

}
