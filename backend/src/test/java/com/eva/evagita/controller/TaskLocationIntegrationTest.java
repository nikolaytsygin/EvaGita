package com.eva.evagita.controller;
import com.eva.evagita.config.FlywayPostgresTestConfiguration;
import com.eva.evagita.model.*;
import com.eva.evagita.repository.UserRepository;
import com.eva.evagita.security.JwtService;
import com.fasterxml.jackson.databind.*;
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
class TaskLocationIntegrationTest extends FlywayPostgresTestConfiguration {
 @Autowired WebApplicationContext context;@Autowired UserRepository users;@Autowired JwtService jwt;
 final ObjectMapper json=new ObjectMapper();MockMvc mvc;String token;Map<String,Object> body;
 @BeforeEach void setup(){mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();String name="place-"+UUID.randomUUID();var u=users.saveAndFlush(new User(name,name+"@example.invalid","synthetic"));token="Bearer "+jwt.generateToken(u);body=new HashMap<>(Map.of("title","Place task","description","Old text","status","TODO","priority","MEDIUM","videoConferenceUrl","https://meet.example.test/room","fileUrl","https://files.example.test/plan","locationUrl","https://maps.example.test/?ll=37.6%2C55.7"));}
 JsonNode create() throws Exception {return json.readTree(mvc.perform(post("/api/tasks").header("Authorization",token).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());}
 JsonNode update(long id) throws Exception {return json.readTree(mvc.perform(put("/api/tasks/"+id).header("Authorization",token).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());}
 @Test void locationCanBeCreatedEditedAndClearedWithoutChangingRichDescriptionOrOtherLinks() throws Exception {
  String doc="{\"type\":\"doc\",\"content\":[{\"type\":\"paragraph\",\"content\":[{\"type\":\"text\",\"text\":\"Rich text\",\"marks\":[{\"type\":\"bold\"}]}]}]}";body.put("descriptionDocument",doc);var first=create();long id=first.get("id").asLong();org.assertj.core.api.Assertions.assertThat(first.get("locationUrl").asText()).isEqualTo(body.get("locationUrl"));
  body.put("description","Rich text");body.remove("descriptionDocument");body.put("taskVersion",first.get("taskVersion").asLong());body.put("locationUrl","https://www.openstreetmap.org/?mlat=55.7&mlon=37.6");var changed=update(id);
  mvc.perform(get("/api/tasks/"+id).header("Authorization",token)).andExpect(jsonPath("$.locationUrl").value(body.get("locationUrl"))).andExpect(jsonPath("$.descriptionDocument").value(doc)).andExpect(jsonPath("$.videoConferenceUrl").value("https://meet.example.test/room")).andExpect(jsonPath("$.fileUrl").value("https://files.example.test/plan"));
  body.put("taskVersion",changed.get("taskVersion").asLong());body.put("locationUrl","");update(id);mvc.perform(get("/api/tasks/"+id).header("Authorization",token)).andExpect(jsonPath("$.locationUrl").isEmpty());
 }
 @Test void omittedAndNullLocationPreserveItForOlderClientsAndStaleOrForeignUpdatesFail() throws Exception {
  var first=create();long id=first.get("id").asLong();String location=first.get("locationUrl").asText();body.remove("locationUrl");body.put("priority","HIGH");body.put("taskVersion",first.get("taskVersion").asLong());var changed=update(id);org.assertj.core.api.Assertions.assertThat(changed.get("locationUrl").asText()).isEqualTo(location);
  mvc.perform(put("/api/tasks/"+id).header("Authorization",token).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isConflict());body.put("taskVersion",changed.get("taskVersion").asLong());body.put("locationUrl",null);org.assertj.core.api.Assertions.assertThat(update(id).get("locationUrl").asText()).isEqualTo(location);
  String name="foreign-"+UUID.randomUUID();var other=users.saveAndFlush(new User(name,name+"@example.invalid","synthetic"));mvc.perform(get("/api/tasks/"+id).header("Authorization","Bearer "+jwt.generateToken(other))).andExpect(status().isNotFound());mvc.perform(get("/api/tasks/"+id)).andExpect(status().isUnauthorized());
 }
 @Test void unsafeAndOverlongLocationsAreRejectedBeforeMutation() throws Exception {
  var first=create();long id=first.get("id").asLong();body.put("taskVersion",first.get("taskVersion").asLong());
  for(String value:List.of("javascript:alert(1)","geo:55.7,37.6","https://user:pass@example.test/map","https://example.test/"+"a".repeat(2048))) {body.put("locationUrl",value);mvc.perform(put("/api/tasks/"+id).header("Authorization",token).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isBadRequest());}
  mvc.perform(get("/api/tasks/"+id).header("Authorization",token)).andExpect(jsonPath("$.locationUrl").value(first.get("locationUrl").asText())).andExpect(jsonPath("$.taskVersion").value(first.get("taskVersion").asLong()));
 }
}
