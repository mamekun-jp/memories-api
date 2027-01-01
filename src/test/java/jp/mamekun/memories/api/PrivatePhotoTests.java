package jp.mamekun.memories.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jp.mamekun.memories.api.job.MessagePhotoCleanupJob;
import jp.mamekun.memories.api.model.Message;
import jp.mamekun.memories.api.repository.MessageRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Private photos in direct messages, including view-once photos that are deleted from disk when opened.
 * Runs on H2; set the TEST_DATASOURCE_* variables (see FeatureFlowTests) to run it on PostgreSQL.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=${TEST_DATASOURCE_URL:jdbc:h2:mem:private-photos;DB_CLOSE_DELAY=-1}",
        "spring.datasource.driverClassName=${TEST_DATASOURCE_DRIVER:org.h2.Driver}",
        "spring.datasource.username=${TEST_DATASOURCE_USERNAME:sa}",
        "spring.datasource.password=${TEST_DATASOURCE_PASSWORD:password}",
        "spring.jpa.database-platform=${TEST_DATASOURCE_DIALECT:org.hibernate.dialect.H2Dialect}",
        "logging.level.org.hibernate.SQL=WARN",
        "logging.level.org.hibernate.type.descriptor.sql=WARN",
        "message.photo-path=${java.io.tmpdir}/memories-test-msg",
        "message.photo-max-bytes=1000"
})
class PrivatePhotoTests {
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3, 4};
    private static final Path PHOTO_DIR = Path.of(System.getProperty("java.io.tmpdir"), "memories-test-msg");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private MessageRepository messageRepository;

    @Autowired
    private MessagePhotoCleanupJob cleanupJob;

    @Test
    void privatePhotosAndViewOnce() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String alice = register("palice" + suffix);
        String bob = register("pbob" + suffix);
        String eve = register("peve" + suffix);
        String aliceId = me(alice).get("id").asText();
        String bobId = me(bob).get("id").asText();

        // Plain uploads must be photos and not too big.
        mvc.perform(auth(alice, photo(bobId, "not a photo".getBytes(), false, false)))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(auth(alice, photo(bobId, new byte[2000], true, false)))
                .andExpect(status().isPayloadTooLarge());
        mvc.perform(auth(alice, photo(aliceId, JPEG, false, false))).andExpect(status().isBadRequest());

        // A regular photo: both people can open it, again and again, and it's never cached.
        JsonNode regular = send(alice, photo(bobId, JPEG, false, false));
        String regularId = regular.get("id").asText();
        assertThat(regular.get("type").asText()).isEqualTo("photo");
        assertThat(regular.get("viewOnce").asBoolean()).isFalse();
        assertThat(regular.get("photoAvailable").asBoolean()).isTrue();
        for (String token : new String[]{alice, bob, bob}) {
            byte[] bytes = mvc.perform(auth(token, get("/api/message/" + regularId + "/photo")))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andReturn().getResponse().getContentAsByteArray();
            assertThat(bytes).isEqualTo(JPEG);
        }
        // Nobody else can.
        mvc.perform(auth(eve, get("/api/message/" + regularId + "/photo"))).andExpect(status().isNotFound());

        // A view-once encrypted photo: the server stores the opaque bytes as they are.
        byte[] cipher = "opaque-ciphertext".getBytes();
        JsonNode once = send(alice, photo(bobId, cipher, true, true));
        String onceId = once.get("id").asText();
        assertThat(once.get("mediaSecured").asBoolean()).isTrue();
        String file = messageRepository.findById(UUID.fromString(onceId)).orElseThrow().getMediaFile();
        assertThat(Files.exists(PHOTO_DIR.resolve(file))).isTrue();

        // The inbox shows it as a photo, with placeholder text for older apps.
        JsonNode inbox = read(bob, get("/api/message/conversations"));
        assertThat(inbox.get(0).get("lastMessageType").asText()).isEqualTo("photo");

        // The sender can't open it; the receiver can, exactly once, and then the file is gone.
        mvc.perform(auth(alice, get("/api/message/" + onceId + "/photo"))).andExpect(status().isForbidden());
        byte[] opened = mvc.perform(auth(bob, get("/api/message/" + onceId + "/photo")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(opened).isEqualTo(cipher);
        assertThat(Files.exists(PHOTO_DIR.resolve(file))).isFalse();
        mvc.perform(auth(bob, get("/api/message/" + onceId + "/photo"))).andExpect(status().isGone());

        JsonNode thread = read(alice, get("/api/message/with/" + bobId));
        JsonNode stored = find(thread, onceId);
        assertThat(stored.get("viewed").asBoolean()).isTrue();
        assertThat(stored.get("photoAvailable").asBoolean()).isFalse();
        // Text messages carry no photo fields.
        call(alice, post("/api/message").contentType(MediaType.APPLICATION_JSON)
                .content("{\"receiver\":\"" + bobId + "\",\"content\":\"hi\"}"));
        JsonNode text = read(bob, get("/api/message/with/" + aliceId));
        assertThat(text.get(text.size() - 1).has("type")).isFalse();

        // Deleting your own photo removes the file for both people.
        String regularFile = messageRepository.findById(UUID.fromString(regularId)).orElseThrow().getMediaFile();
        call(alice, delete("/api/message/" + regularId));
        assertThat(Files.exists(PHOTO_DIR.resolve(regularFile))).isFalse();

        // The receiver deleting an unopened view-once photo also deletes the file.
        String unopenedId = send(alice, photo(bobId, JPEG, true, false)).get("id").asText();
        String unopenedFile = messageRepository.findById(UUID.fromString(unopenedId)).orElseThrow().getMediaFile();
        call(bob, delete("/api/message/" + unopenedId));
        assertThat(Files.exists(PHOTO_DIR.resolve(unopenedFile))).isFalse();

        // Unopened view-once photos expire.
        String oldId = send(alice, photo(bobId, JPEG, true, false)).get("id").asText();
        Message old = messageRepository.findById(UUID.fromString(oldId)).orElseThrow();
        String oldFile = old.getMediaFile();
        old.setSentAt(ZonedDateTime.now().minusDays(30));
        messageRepository.save(old);
        cleanupJob.deleteExpiredViewOncePhotos();
        assertThat(Files.exists(PHOTO_DIR.resolve(oldFile))).isFalse();
        mvc.perform(auth(bob, get("/api/message/" + oldId + "/photo"))).andExpect(status().isGone());

        // Deleting an account removes the photos it sent or received.
        String lastFile = messageRepository.findById(UUID.fromString(
                send(bob, photo(aliceId, JPEG, false, false)).get("id").asText())).orElseThrow().getMediaFile();
        call(bob, delete("/api/users/me"));
        assertThat(Files.exists(PHOTO_DIR.resolve(lastFile))).isFalse();
    }

    /** One account on two phones: both keys stay available for decrypting older messages. */
    @Test
    void keyHistoryKeepsOlderKeys() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String carol = register("kcarol" + suffix);
        String dave = register("kdave" + suffix);
        String carolId = me(carol).get("id").asText();

        assertThat(read(dave, get("/api/key/user/" + carolId + "/history"))).isEmpty();
        for (String key : new String[]{"phone-one-key", "phone-two-key", "phone-one-key"}) {
            call(carol, post("/api/key").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"publicKey\":\"" + key + "\"}"));
        }
        JsonNode history = read(dave, get("/api/key/user/" + carolId + "/history"));
        // Current key first, each key once.
        assertThat(history).hasSize(2);
        assertThat(history.get(0).asText()).isEqualTo("phone-one-key");
        assertThat(history.get(1).asText()).isEqualTo("phone-two-key");

        call(carol, delete("/api/users/me"));
        assertThat(read(dave, get("/api/key/user/" + carolId + "/history"))).isEmpty();
    }

    private MockHttpServletRequestBuilder photo(String receiver, byte[] bytes, boolean viewOnce, boolean secured) {
        return multipart("/api/message/photo")
                .file(new MockMultipartFile("file", "photo.bin", MediaType.APPLICATION_OCTET_STREAM_VALUE, bytes))
                .param("receiver", receiver)
                .param("viewOnce", String.valueOf(viewOnce))
                .param("secured", String.valueOf(secured));
    }

    private JsonNode send(String token, MockHttpServletRequestBuilder request) throws Exception {
        String response = mvc.perform(auth(token, request)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(response);
    }

    private String register(String username) throws Exception {
        String body = "{\"username\":\"" + username + "\",\"email\":\"" + username + "@example.com\",\"password\":\"secret123\"}";
        String response = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("token").asText();
    }

    private JsonNode me(String token) throws Exception {
        return read(token, get("/api/users/me"));
    }

    private MockHttpServletRequestBuilder auth(String token, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + token);
    }

    private void call(String token, MockHttpServletRequestBuilder request) throws Exception {
        mvc.perform(auth(token, request)).andExpect(status().is2xxSuccessful());
    }

    private JsonNode read(String token, MockHttpServletRequestBuilder request) throws Exception {
        String response = mvc.perform(auth(token, request)).andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(response);
    }

    private static JsonNode find(JsonNode array, String id) {
        for (JsonNode node : array) {
            if (node.get("id").asText().equals(id)) {
                return node;
            }
        }
        throw new AssertionError("Message " + id + " not found");
    }
}
