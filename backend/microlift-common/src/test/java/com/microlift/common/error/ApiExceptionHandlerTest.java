package com.microlift.common.error;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

class ApiExceptionHandlerTest {

    private static final String PROBLEM_JSON = "application/problem+json";

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new SampleController())
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void invalidBodyIsReportedFieldByField() throws Exception {
        mvc.perform(post("/sample").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\",\"amount\":-5}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[?(@.field == 'name')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field == 'amount')]").exists());
    }

    @Test
    void malformedJsonIsABadRequest() throws Exception {
        mvc.perform(post("/sample").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON));
    }

    @Test
    void missingResourceIsNotFound() throws Exception {
        mvc.perform(get("/sample/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Sample not found"));
    }

    @Test
    void wrongStateIsAConflict() throws Exception {
        mvc.perform(get("/sample/conflict")).andExpect(status().isConflict());
    }

    @Test
    void badArgumentIsABadRequest() throws Exception {
        mvc.perform(get("/sample/illegal"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Unknown status"));
    }

    @Test
    void responseStatusExceptionKeepsItsStatus() throws Exception {
        mvc.perform(get("/sample/teapot"))
                .andExpect(status().isIAmATeapot())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON));
    }

    @Test
    void databaseConstraintIsAConflictWithoutDetails() throws Exception {
        mvc.perform(get("/sample/constraint"))
                .andExpect(status().isConflict())
                .andExpect(content().string(not(containsString("uk_secret_index"))));
    }

    @Test
    void unexpectedErrorsNeverLeakInternals() throws Exception {
        mvc.perform(get("/sample/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."))
                .andExpect(content().string(not(containsString("jdbc:mysql://internal-host"))));
    }

    record SampleRequest(@NotBlank String name, @Positive double amount) {
    }

    @RestController
    static class SampleController {

        @PostMapping("/sample")
        String create(@Valid @RequestBody SampleRequest request) {
            return request.name();
        }

        @GetMapping("/sample/{what}")
        String fail(@PathVariable String what) {
            switch (what) {
                case "missing" -> throw new ResourceNotFoundException("Sample not found");
                case "conflict" -> throw new ConflictException("Already processed");
                case "illegal" -> throw new IllegalArgumentException("Unknown status");
                case "teapot" -> throw new ResponseStatusException(HttpStatus.I_AM_A_TEAPOT, "Short and stout");
                case "constraint" -> throw new DataIntegrityViolationException("Duplicate entry for uk_secret_index");
                default -> throw new IllegalStateException("cannot reach jdbc:mysql://internal-host/db");
            }
        }
    }
}
