package com.eva.evagita.controller;
import com.eva.evagita.config.FlywayPostgresTestConfiguration;
import com.eva.evagita.model.*;
import com.eva.evagita.repository.*;
import com.eva.evagita.security.JwtService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest(properties={"spring.main.allow-bean-definition-overriding=true","spring.flyway.enabled=true","spring.jpa.hibernate.ddl-auto=validate","outbox.dispatch-enabled=false"})
@Import(TaskSharingIntegrationTest.NoRabbit.class) @Transactional
class TaskDescriptionIntegrationTest extends FlywayPostgresTestConfiguration {
 @Autowired WebApplicationContext context;@Autowired UserRepository users;@Autowired JwtService jwt;
 final ObjectMapper json=new ObjectMapper();
 @Test void richDocumentPersistsDerivesTextRetainsVersionAndOwnership() throws Exception {
  MockMvc mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();String name="doc-"+UUID.randomUUID();User owner=users.saveAndFlush(new User(name,name+"@example.invalid","synthetic"));String token="Bearer "+jwt.generateToken(owner);
  String doc="{\"type\":\"doc\",\"content\":[{\"type\":\"paragraph\",\"content\":[{\"type\":\"text\",\"text\":\"Formatted\",\"marks\":[{\"type\":\"bold\"}]}]}]}";
  Map<String,Object> body=new HashMap<>(Map.of("title","Rich","description","Untrusted derived text","descriptionDocument",doc,"status","TODO","priority","MEDIUM"));
  var created=json.readTree(mvc.perform(post("/api/tasks").header("Authorization",token).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isCreated()).andExpect(jsonPath("$.description").value("Formatted")).andExpect(jsonPath("$.descriptionDocument").isString()).andReturn().getResponse().getContentAsString());long id=created.get("id").asLong();long version=created.get("taskVersion").asLong();
  mvc.perform(get("/api/tasks/"+id).header("Authorization",token)).andExpect(jsonPath("$.descriptionDocument").value(created.get("descriptionDocument").asText()));
  body.remove("descriptionDocument");body.put("description","Formatted");body.put("priority","HIGH");body.put("taskVersion",version);
  var updated=json.readTree(mvc.perform(put("/api/tasks/"+id).header("Authorization",token).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isOk()).andExpect(jsonPath("$.descriptionDocument").isString()).andReturn().getResponse().getContentAsString());
  mvc.perform(put("/api/tasks/"+id).header("Authorization",token).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isConflict());
  body.put("taskVersion",updated.get("taskVersion").asLong());body.put("descriptionDocument","{\"type\":\"script\"}");
  mvc.perform(put("/api/tasks/"+id).header("Authorization",token).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isBadRequest());
  mvc.perform(get("/api/tasks/"+id).header("Authorization",token)).andExpect(jsonPath("$.taskVersion").value(updated.get("taskVersion").asLong())).andExpect(jsonPath("$.description").value("Formatted"));
  body.remove("descriptionDocument");body.put("description","Legacy edited text");mvc.perform(put("/api/tasks/"+id).header("Authorization",token).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isOk()).andExpect(jsonPath("$.descriptionDocument").isEmpty());
  String otherName="other-"+UUID.randomUUID();User other=users.saveAndFlush(new User(otherName,otherName+"@example.invalid","synthetic"));mvc.perform(get("/api/tasks/"+id).header("Authorization","Bearer "+jwt.generateToken(other))).andExpect(status().isNotFound());mvc.perform(get("/api/tasks/"+id)).andExpect(status().isUnauthorized());
 }
}
