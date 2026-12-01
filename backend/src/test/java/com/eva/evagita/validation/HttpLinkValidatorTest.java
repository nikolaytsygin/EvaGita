package com.eva.evagita.validation;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class HttpLinkValidatorTest {
    private final HttpLinkValidator validator = new HttpLinkValidator();
    @ParameterizedTest @NullAndEmptySource
    @ValueSource(strings = {" ", "https://meet.example.org/room?key=a%20b#join", "http://files.example.org/doc", "https://example.org:8443/path"})
    void acceptsOptionalHttpLinks(String value) { assertThat(validator.isValid(value, null)).isTrue(); }
    @ParameterizedTest
    @ValueSource(strings = {"javascript:alert(1)", "data:text/html,test", "file:///etc/passwd", "ftp://example.org/file", "//example.org/file", "https://user:pass@example.org/file", "https://", "https://example.org/\nheader", "https://example.org:99999"})
    void rejectsUnsafeLinks(String value) { assertThat(validator.isValid(value, null)).isFalse(); }
    @Test void rejectsExcessiveLength() { assertThat(validator.isValid("https://example.org/" + "x".repeat(2048), null)).isFalse(); }
}
