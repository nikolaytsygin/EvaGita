package com.eva.evagita.service;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.eva.evagita.model.Task;
import static org.assertj.core.api.Assertions.*;
class TaskDescriptionTest {
    static final String DOC="""
        {"type":"doc","content":[{"type":"heading","attrs":{"level":2},"content":[{"type":"text","text":"План","marks":[{"type":"bold"}]}]},{"type":"paragraph","content":[{"type":"text","text":"Ссылка","marks":[{"type":"link","attrs":{"href":"https://example.test/plan"}},{"type":"textStyle","attrs":{"fontFamily":"Georgia","fontSize":"18px"}}]}]},{"type":"taskList","content":[{"type":"taskItem","attrs":{"checked":true},"content":[{"type":"paragraph","content":[{"type":"text","text":"Проверить"}]}]}]}]}
        """;
    @Test void documentIsValidatedAndPlainTextDerived() { assertThat(TaskDescription.parse(DOC).text()).isEqualTo("План\nСсылка\nПроверить"); }
    @ParameterizedTest @ValueSource(strings={"{}","<script>alert(1)</script>","{\"type\":\"doc\",\"content\":[{\"type\":\"image\",\"attrs\":{\"src\":\"javascript:alert(1)\"}}]}","{\"type\":\"doc\",\"content\":[{\"type\":\"paragraph\",\"attrs\":{\"onclick\":\"alert(1)\"}}]}"})
    void rejectsUnsupportedContent(String value) { assertThatThrownBy(()->TaskDescription.parse(value)).isInstanceOf(IllegalArgumentException.class); }
    @ParameterizedTest @ValueSource(strings={"javascript:alert(1)","data:text/html,test","https://user:pass@example.test","https://example.test/a b"})
    void rejectsUnsafeLinks(String href) { assertThatThrownBy(()->TaskDescription.parse(DOC.replace("https://example.test/plan",href))).isInstanceOf(IllegalArgumentException.class); }
    @Test void rejectsStylesAndExcessiveDepthOrSize() {
        assertThatThrownBy(()->TaskDescription.parse(DOC.replace("Georgia","url(https://evil.test)"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->TaskDescription.parse(" ".repeat(200001))).isInstanceOf(IllegalArgumentException.class);
        String deep="{\"type\":\"doc\",\"content\":["+"{\"type\":\"blockquote\",\"content\":[".repeat(32)+"{\"type\":\"paragraph\"}"+"]}".repeat(32)+"]}";
        assertThatThrownBy(()->TaskDescription.parse(deep)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void legacyMetadataUpdatesPreserveFormattingAndTextChangesClearIt() {
        Task existing=new Task();existing.setDescription("План\nСсылка\nПроверить");existing.setDescriptionDocument(DOC);Task patch=new Task();patch.setDescription(existing.getDescription());TaskDescription.apply(patch,existing);assertThat(existing.getDescriptionDocument()).isEqualTo(DOC);
        patch.setDescription("New plain text");TaskDescription.apply(patch,existing);assertThat(existing.getDescriptionDocument()).isNull();assertThat(existing.getDescription()).isEqualTo("New plain text");
        patch.setDescriptionDocument(DOC);TaskDescription.apply(patch,existing);assertThat(existing.getDescription()).isEqualTo("План\nСсылка\nПроверить");
        patch.setDescriptionDocument(null);patch.setDescription("");TaskDescription.apply(patch,existing);assertThat(existing.getDescriptionDocument()).isNull();assertThat(existing.getDescription()).isEmpty();
    }
}
