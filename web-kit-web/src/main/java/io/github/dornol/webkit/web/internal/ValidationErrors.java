package io.github.dornol.webkit.web.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.context.MessageSource;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.http.ProblemDetail;
import org.springframework.validation.Errors;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.MethodValidationResult;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;

/** Creates the response for the validation errors of Spring. */
public final class ValidationErrors {

    private final WebKitMessages messages;

    public ValidationErrors(WebKitMessages messages) {
        this.messages = messages;
    }

    public ProblemDetail problem(Errors source, @Nullable MessageSource messageSource) {
        List<Map<String, String>> errors = new ArrayList<>();
        add(errors, "", source, messageSource);
        return problem(errors);
    }

    public ProblemDetail problem(MethodValidationResult source, @Nullable MessageSource messageSource) {
        List<Map<String, String>> errors = new ArrayList<>();
        for (ParameterValidationResult result : source.getParameterValidationResults()) {
            String index = result.getContainerIndex() != null ? "[" + result.getContainerIndex() + "]" : "";
            if (result instanceof ParameterErrors beanErrors) {
                add(errors, index.isEmpty() ? "" : index + ".", beanErrors, messageSource);
                continue;
            }
            String name = result.getMethodParameter().getParameterName();
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                errors.add(Problems.error(name != null ? name + index : null, message(error, messageSource)));
            }
        }
        for (MessageSourceResolvable error : source.getCrossParameterValidationResults()) {
            errors.add(Problems.error(null, message(error, messageSource)));
        }
        return problem(errors);
    }

    private ProblemDetail problem(List<Map<String, String>> errors) {
        return Problems.validationFailed(messages.get(WebKitMessages.VALIDATION_FAILED), errors);
    }

    private void add(List<Map<String, String>> target, String prefix, Errors source,
            @Nullable MessageSource messageSource) {
        for (ObjectError error : source.getAllErrors()) {
            String field = error instanceof FieldError fieldError ? prefix + fieldError.getField() : null;
            target.add(Problems.error(field, message(error, messageSource)));
        }
    }

    private String message(MessageSourceResolvable error, @Nullable MessageSource messageSource) {
        MessageSourceResolvable resolvable = error;
        if (error instanceof FieldError fieldError && fieldError.isBindingFailure()) {
            // The default message contains class names and the rejected value.
            resolvable = new DefaultMessageSourceResolvable(
                    error.getCodes(), error.getArguments(), messages.get(WebKitMessages.TYPE_MISMATCH)) {
                @Override
                public boolean shouldRenderDefaultMessage() {
                    return false;
                }
            };
        }
        String message = messageSource != null && resolvable.getDefaultMessage() != null
                ? messageSource.getMessage(resolvable, LocaleContextHolder.getLocale())
                : resolvable.getDefaultMessage();
        return message != null ? message : messages.get(WebKitMessages.VALIDATION_FAILED);
    }
}
