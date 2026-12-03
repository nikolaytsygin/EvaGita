package com.eva.evagita.controller;

import com.eva.evagita.config.FlywayPostgresTestConfiguration;
import com.eva.evagita.model.*;
import com.eva.evagita.repository.*;
import com.eva.evagita.security.JwtService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.main.allow-bean-definition-overriding=true","spring.flyway.enabled=true","spring.jpa.hibernate.ddl-auto=validate","outbox.dispatch-enabled=false"})
@Import(TaskSharingIntegrationTest.NoRabbit.class)
@Transactional
class TagsRemovalIntegrationTest extends FlywayPostgresTestConfiguration {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired TaskRepository tasks;
    @Autowired JwtService jwt;
    @Test void retiredRoutesAreNotFoundAndTasksHaveNoTagProperty() throws Exception {
        MockMvc mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String name="without-tags-"+UUID.randomUUID(); User owner=users.saveAndFlush(new User(name,name+"@example.invalid","synthetic"));
        Task task=new Task(); task.setTitle("Task survives tag removal"); task.setUser(owner); task=tasks.saveAndFlush(task);
        String token="Bearer "+jwt.generateToken(owner);
        for(String path : new String[]{"/api/tags","/api/tags/1","/api/tasks/"+task.getId()+"/tags"}) mvc.perform(get(path).header("Authorization",token)).andExpect(status().isNotFound());
        mvc.perform(post("/api/tasks/"+task.getId()+"/tags/1").header("Authorization",token)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/tasks/"+task.getId()+"/tags/1").header("Authorization",token)).andExpect(status().isNotFound());
        mvc.perform(get("/api/tasks/"+task.getId()).header("Authorization",token)).andExpect(status().isOk()).andExpect(jsonPath("$.title").value(task.getTitle())).andExpect(jsonPath("$.tags").doesNotExist());
        mvc.perform(get("/api/tasks").header("Authorization",token)).andExpect(status().isOk()).andExpect(jsonPath("$[0].tags").doesNotExist());
        mvc.perform(get("/api/tasks/"+task.getId())).andExpect(status().isUnauthorized());
    }
}
