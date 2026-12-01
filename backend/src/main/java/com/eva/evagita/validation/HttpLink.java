package com.eva.evagita.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.*;

@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = HttpLinkValidator.class)
public @interface HttpLink {
    String message() default "Ссылка должна быть HTTP/HTTPS-адресом без логина и пароля (до 2048 символов)";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}
