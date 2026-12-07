package cl.duocuc.rinconsur.user.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.constraints.Pattern;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import static java.lang.annotation.ElementType.*;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

@Pattern(regexp = "(?:\\p{L}[\\p{L}\\p{M}]*(?:(?:\\p{Zs}+|['’-])\\p{L}[\\p{L}\\p{M}]*)*)?")
@Constraint(validatedBy = {})
@Target({FIELD, METHOD, PARAMETER, ANNOTATION_TYPE, TYPE_USE})
@Retention(RUNTIME)
public @interface NombrePersona {
    String message() default "Usa solo letras, espacios, guiones y apóstrofes";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}
