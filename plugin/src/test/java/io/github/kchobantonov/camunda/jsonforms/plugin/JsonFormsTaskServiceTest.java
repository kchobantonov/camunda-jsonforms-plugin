package io.github.kchobantonov.camunda.jsonforms.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.kchobantonov.camunda.jsonforms.plugin.validation.DefaultJsonFormsValidator;
import io.github.kchobantonov.camunda.jsonforms.plugin.validation.JsonFormsValidator;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import org.camunda.bpm.engine.AuthorizationException;
import org.camunda.bpm.engine.ProcessEngine;
import org.camunda.bpm.engine.delegate.VariableScope;
import org.camunda.bpm.engine.impl.cfg.ProcessEngineConfigurationImpl;
import org.camunda.bpm.engine.impl.cfg.ProcessEnginePlugin;
import org.camunda.bpm.engine.impl.cfg.StandaloneInMemProcessEngineConfiguration;
import org.camunda.bpm.engine.impl.form.validator.FormFieldValidator;
import org.camunda.bpm.engine.repository.DeploymentBuilder;
import org.camunda.bpm.engine.runtime.ProcessInstance;
import org.camunda.bpm.engine.task.Task;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Whether a task completed <em>without</em> a form is still held to the form's schema.
 *
 * <p>Validation lives in the form handler, and only {@code FormService.submitTaskForm} invokes one.
 * {@code TaskService.complete} runs {@code CompleteTaskCmd}, which does not - so every schema in an
 * application was enforced on one route and not the other, and the engine's own REST API {@code
 * POST /task/{id}/complete} maps straight onto the route with no validation.
 *
 * <p>Driven through a real in-memory engine, because the whole question is which engine command
 * path reaches the validator. Stand-ins would only prove that the code calls what it was written to
 * call.
 */
class JsonFormsTaskServiceTest {

    private static final String PROCESS = "CompletionTest";
    private static final String BPMN = "completion.bpmn";

    private ProcessEngine engine;

    /** The bean {@code ${jsonFormsValidator}} resolves to - counts its runs, validates for real. */
    private CountingValidator validator;

    @AfterEach
    void tearDown() {
        if (engine != null) {
            engine.close();
            engine = null;
        }
    }

    // ---- the gap, and that it is closed -------------------------------------------------

    /**
     * Load-bearing. {@code confirmed} is pinned to {@code const: true} by the schema, and the
     * submission says false - the shape of "I did not do the check, grant it anyway". Through
     * {@code submitTaskForm} this was always refused; through {@code complete} it was accepted.
     */
    @Test
    void aCompletionThatViolatesTheSchemaIsRefused() {
        String taskId = startAndGetTask(withValidation());

        assertThrows(
                JsonFormsValidatorException.class,
                () -> engine.getTaskService().complete(taskId, accept(false, "checked")));

        assertNotNull(task(), "the task must still be open after a refused completion");
    }

    /**
     * The clause a completion-time listener could never enforce - it cannot see what was submitted.
     */
    @Test
    void aCompletionCarryingAnUndeclaredVariableIsRefused() {
        String taskId = startAndGetTask(withValidation());

        Map<String, Object> submitted = accept(true, "checked");
        submitted.put("smuggled", "value");

        assertThrows(
                JsonFormsValidatorException.class,
                () -> engine.getTaskService().complete(taskId, submitted));
    }

    /** {@code readOnly} means the form shows it; it does not mean a completion may rewrite it. */
    @Test
    void aCompletionRewritingAReadOnlyValueIsRefused() {
        String taskId = startAndGetTask(withValidation());

        Map<String, Object> submitted = accept(true, "checked");
        submitted.put("subjectId", "somebody-else");

        assertThrows(
                JsonFormsValidatorException.class,
                () -> engine.getTaskService().complete(taskId, submitted));
    }

    /** A conditional requirement, missed on the same route. */
    @Test
    void aCompletionMissingAConditionallyRequiredFieldIsRefused() {
        String taskId = startAndGetTask(withValidation());

        Map<String, Object> submitted = new HashMap<>();
        submitted.put("action", "accept");
        submitted.put("confirmed", Boolean.TRUE);
        // no notes, which the schema requires when the action is accept

        assertThrows(
                JsonFormsValidatorException.class,
                () -> engine.getTaskService().complete(taskId, submitted));
    }

    /** And a valid one still completes - the point is a gate, not a wall. */
    @Test
    void aCompletionThatSatisfiesTheSchemaGoesThrough() {
        String taskId = startAndGetTask(withValidation());

        engine.getTaskService().complete(taskId, accept(true, "identity checked by phone"));

        assertNull(task(), "the task should be gone once completed");
        assertEquals(0, engine.getRuntimeService().createProcessInstanceQuery().count());
    }

    /** The branch with no extra requirements still works - the conditional is respected. */
    @Test
    void aCompletionOnTheOtherBranchIsNotHeldToTheAcceptRules() {
        String taskId = startAndGetTask(withValidation());

        Map<String, Object> submitted = new HashMap<>();
        submitted.put("action", "decline");

        engine.getTaskService().complete(taskId, submitted);

        assertNull(task());
    }

    // ---- that the change is what closed it ----------------------------------------------

    /**
     * The counterpart, and what makes the rest of this file mean something: with the plugin left
     * out, the identical completion is accepted. This is the behaviour every application on this
     * library has today.
     */
    @Test
    void withoutThePluginTheSameCompletionIsAccepted() {
        String taskId = startAndGetTask(withoutTaskServicePlugin());

        engine.getTaskService().complete(taskId, accept(false, "checked"));

        assertNull(task(), "unguarded, complete() never reaches the schema");
    }

    /** Belt and braces: the route that always validated still does, with the plugin installed. */
    @Test
    void submitTaskFormStillValidatesAsItAlwaysDid() {
        String taskId = startAndGetTask(withValidation());

        assertThrows(
                JsonFormsValidatorException.class,
                () -> engine.getFormService().submitTaskForm(taskId, accept(false, "checked")));
    }

    /** A successful submission proves validation is neither skipped nor duplicated. */
    @Test
    void submitTaskFormRunsThePropertyValidatorOnce() {
        String taskId = startAndGetTask(withValidation());
        engine.getFormService().submitTaskForm(taskId, accept(true, "review checked"));
        assertEquals(1, validator.runs());
        assertNull(task());
    }

    @Test
    void completeRunsThePropertyValidatorOnce() {
        String taskId = startAndGetTask(withValidation());
        engine.getTaskService().complete(taskId, accept(true, "review checked"));
        assertEquals(1, validator.runs());
        assertNull(task());
    }

    /** Native field validators do not opt a task into JSON Forms validation. */
    @Test
    void nativeFieldValidationRemainsIndependentOfJsonForms() throws Exception {
        var configuration = withValidation();
        var nativeRuns = new AtomicInteger();
        configuration
                .getBeans()
                .put(
                        "nativeFieldValidator",
                        (FormFieldValidator)
                                (value, context) -> {
                                    nativeRuns.incrementAndGet();
                                    return true;
                                });
        engine = configuration.buildProcessEngine();
        String source;
        try (var resource = getClass().getClassLoader().getResourceAsStream(BPMN)) {
            source = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        }
        source =
                source.replaceAll(
                        "(?s)<camunda:properties>.*?</camunda:properties>",
                        Matcher.quoteReplacement(
                                """
          <camunda:formData><camunda:formField id="notes" type="string">
            <camunda:validation><camunda:constraint name="validator" config="${nativeFieldValidator}"/></camunda:validation>
          </camunda:formField></camunda:formData>
          """));
        engine.getRepositoryService()
                .createDeployment()
                .addString("native-field.bpmn", source)
                .addClasspathResource("forms/Decision.schema.json")
                .deploy();
        engine.getRuntimeService().startProcessInstanceByKey(PROCESS);
        engine.getTaskService().complete(task().getId(), accept(false, "native completion"));
        assertEquals(0, validator.runs());
        assertEquals(0, nativeRuns.get());
        engine.getRuntimeService().startProcessInstanceByKey(PROCESS);
        engine.getFormService().submitTaskForm(task().getId(), accept(false, "native form"));
        assertEquals(0, validator.runs());
        assertEquals(1, nativeRuns.get());
        assertNull(task());
    }

    // ---- opt-in ---------------------------------------------------------------------------

    /**
     * A task that never asked for JsonForms validation is unaffected. This matters more than it
     * looks: the plugin is installed engine-wide, and every other process on the engine keeps
     * completing exactly as it did.
     */
    @Test
    void aTaskWithNoValidatorIsCompletedUnchanged() {
        String taskId = startAndGetTask(withValidationRemoved());

        Map<String, Object> submitted = new HashMap<>();
        submitted.put("anything", "at all");

        engine.getTaskService().complete(taskId, submitted);

        assertNull(task());
    }

    /** The error has to name the field, or the caller is told only that something was wrong. */
    @Test
    void theRefusalNamesTheFieldThatFailed() {
        String taskId = startAndGetTask(withValidation());

        JsonFormsValidatorException thrown =
                assertThrows(
                        JsonFormsValidatorException.class,
                        () -> engine.getTaskService().complete(taskId, accept(false, "checked")));

        List<String> paths =
                thrown.toJsonFormsErrors().stream()
                        .map(JsonFormsErrorObject::getInstancePath)
                        .toList();
        assertTrue(paths.contains("/confirmed"), "expected an error on /confirmed, got " + paths);
    }

    /**
     * Pins a deliberate fail-open, so that changing it is a decision rather than an accident.
     *
     * <p>With no schema resource in the deployment there is nothing to validate against, and {@code
     * DefaultJsonFormsValidator} passes the submission. Refusing instead would take down every form
     * whose schema has not been deployed yet, which is not that class's call - but it does mean a
     * renamed or omitted {@code .schema.json} disables {@code readOnly}, {@code const} and {@code
     * additionalProperties} for that form, everywhere, at once. It now says so in the log; this is
     * here so the silence cannot come back unnoticed.
     */
    @Test
    void aFormWhoseSchemaWasNeverDeployedIsNotValidated() {
        engine = withValidation().buildProcessEngine();
        engine.getRepositoryService()
                .createDeployment()
                .addClasspathResource("completion.bpmn") // and deliberately not the schema
                .deploy();

        ProcessInstance instance = engine.getRuntimeService().startProcessInstanceByKey(PROCESS);
        String taskId =
                engine.getTaskService()
                        .createTaskQuery()
                        .processInstanceId(instance.getId())
                        .singleResult()
                        .getId();

        engine.getTaskService().complete(taskId, accept(false, "checked"));

        assertNull(task(), "with no schema there is nothing to refuse against");
    }

    @Test
    void unauthorizedCompletionDoesNotRunTheValidator() {
        String taskId = startAndGetTask(withValidation());
        engine.getProcessEngineConfiguration().setAuthorizationEnabled(true);
        engine.getIdentityService().setAuthenticatedUserId("unprivileged");
        try {
            assertThrows(
                    AuthorizationException.class,
                    () -> engine.getTaskService().complete(taskId, accept(false, "checked")));
            assertEquals(0, validator.runs());
        } finally {
            engine.getIdentityService().clearAuthentication();
        }
        assertNotNull(task());
    }

    // ---- fixture --------------------------------------------------------------------------

    private Map<String, Object> accept(boolean confirmed, String notes) {
        Map<String, Object> submitted = new HashMap<>();
        submitted.put("action", "accept");
        submitted.put("confirmed", confirmed);
        submitted.put("notes", notes);
        return submitted;
    }

    private Task task() {
        return engine.getTaskService().createTaskQuery().singleResult();
    }

    private String startAndGetTask(ProcessEngineConfigurationImpl configuration) {
        return startAndGetTask(configuration, BPMN, PROCESS);
    }

    private String startAndGetTask(
            ProcessEngineConfigurationImpl configuration, String bpmn, String processKey) {
        engine = configuration.buildProcessEngine();

        DeploymentBuilder deployment =
                engine.getRepositoryService()
                        .createDeployment()
                        .addClasspathResource(bpmn)
                        .addClasspathResource("forms/Decision.schema.json")
                        .addClasspathResource("forms/Decision.json");
        deployment.deploy();

        ProcessInstance instance = engine.getRuntimeService().startProcessInstanceByKey(processKey);
        Task task =
                engine.getTaskService()
                        .createTaskQuery()
                        .processInstanceId(instance.getId())
                        .singleResult();
        assertNotNull(task, "the process should be waiting on the user task");
        return task.getId();
    }

    /** The engine as an application using this library would configure it, plugin included. */
    private ProcessEngineConfigurationImpl withValidation() {
        return engineConfiguration(true, true);
    }

    /** The same engine before this change: form rendering, but complete() unguarded. */
    private ProcessEngineConfigurationImpl withoutTaskServicePlugin() {
        return engineConfiguration(true, false);
    }

    /** The parse listener is what installs the validator; without it the task declares none. */
    private ProcessEngineConfigurationImpl withValidationRemoved() {
        return engineConfiguration(false, true);
    }

    private ProcessEngineConfigurationImpl engineConfiguration(
            boolean parseListener, boolean taskServicePlugin) {
        StandaloneInMemProcessEngineConfiguration configuration =
                new StandaloneInMemProcessEngineConfiguration();
        configuration.setJdbcUrl(
                "jdbc:h2:mem:jsonforms-"
                        + System.nanoTime()
                        + ";DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE");
        configuration.setProcessEngineName("jsonforms-" + System.nanoTime());
        configuration.setJobExecutorActivate(false);

        // ${jsonFormsValidator} in the BPMN resolves against the engine's bean map
        validator = new CountingValidator();
        Map<Object, Object> beans = new HashMap<>();
        beans.put("jsonFormsValidator", validator);
        configuration.setBeans(beans);

        List<ProcessEnginePlugin> plugins = new ArrayList<>();
        if (parseListener) {
            plugins.add(new JsonFormsParseListenerProcessEnginePlugin());
        }
        if (taskServicePlugin) {
            plugins.add(new JsonFormsTaskServicePlugin());
        }
        configuration.setProcessEnginePlugins(plugins);

        return configuration;
    }

    /** Counts actual whole-submission schema validation. */
    static class CountingValidator implements JsonFormsValidator {
        private final DefaultJsonFormsValidator delegate = new DefaultJsonFormsValidator(null);
        private final AtomicInteger runs = new AtomicInteger();

        @Override
        public boolean validate(Map<String, Object> submittedValues, VariableScope variableScope) {
            runs.incrementAndGet();
            return delegate.validate(submittedValues, variableScope);
        }

        int runs() {
            return runs.get();
        }
    }
}
