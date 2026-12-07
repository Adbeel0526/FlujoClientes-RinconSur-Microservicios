package cl.duocuc.rinconsur.user.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.constraints.Pattern;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import static java.lang.annotation.ElementType.*;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

@Pattern(regexp = "(?:[0-9]{9})?")
@Constraint(validatedBy = {})
@Target({FIELD, METHOD, PARAMETER, ANNOTATION_TYPE, TYPE_USE})
@Retention(RUNTIME)
public @interface TelefonoChileno {
    String message() default "El teléfono debe contener nueve dígitos nacionales";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};

    final class Formato {
        private Formato() {}

        static String nacional(String valor) {
            if (valor == null || valor.isBlank()) {
                return valor == null ? null : "";
            }
            String numero = valor.strip().replaceAll("[ ().-]", "");
            if (numero.startsWith("+56")) {
                numero = numero.substring(3);
            }
            return numero.isEmpty() ? valor.strip() : numero;
        }
    }
}
