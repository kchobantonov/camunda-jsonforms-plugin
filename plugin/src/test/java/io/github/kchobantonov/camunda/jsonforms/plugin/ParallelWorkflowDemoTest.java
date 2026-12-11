package io.github.kchobantonov.camunda.jsonforms.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.camunda.bpm.engine.ProcessEngine;
import org.camunda.bpm.engine.ProcessEngineException;
import org.camunda.bpm.engine.impl.cfg.StandaloneInMemProcessEngineConfiguration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Verifies the actual BPMN shipped by the workflow page, including its parallel join. */
class ParallelWorkflowDemoTest {
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void eitherParallelCompletionOrderReachesTheJoinAndSuspensionDoesNotCompleteTasks(
            boolean reviewFirst) throws Exception {
        String name = "parallel-demo-" + System.nanoTime();
        ProcessEngine engine =
                new StandaloneInMemProcessEngineConfiguration()
                        .setProcessEngineName(name)
                        .setJdbcUrl("jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1")
                        .setDatabaseSchemaUpdate("true")
                        .setJobExecutorActivate(false)
                        .buildProcessEngine();
        try {
            try (var resource =
                    Files.newInputStream(
                            Path.of(
                                    "../demo/src/main/resources/processes/workflow/parallel-review.bpmn"))) {
                engine.getRepositoryService()
                        .createDeployment()
                        .addInputStream("parallel-review.bpmn", resource)
                        .deploy();
            }
            var instance =
                    engine.getFormService()
                            .submitStartForm(
                                    engine.getRepositoryService()
                                            .createProcessDefinitionQuery()
                                            .processDefinitionKey("parallel-review")
                                            .singleResult()
                                            .getId(),
                                    Map.of("requestName", "Demo request"));
            var timer =
                    engine.getManagementService()
                            .createJobQuery()
                            .processInstanceId(instance.getId())
                            .singleResult();
            assertNotNull(timer);
            engine.getManagementService().executeJob(timer.getId());
            var query =
                    engine.getTaskService().createTaskQuery().processInstanceId(instance.getId());
            assertEquals(2, query.count());
            var tasks = query.list();
            var first =
                    tasks.stream()
                            .filter(
                                    task ->
                                            task.getTaskDefinitionKey()
                                                    .equals(reviewFirst ? "review" : "budget"))
                            .findFirst()
                            .orElseThrow();
            engine.getRepositoryService()
                    .suspendProcessDefinitionById(instance.getProcessDefinitionId());
            assertThrows(
                    ProcessEngineException.class,
                    () ->
                            engine.getRuntimeService()
                                    .startProcessInstanceById(instance.getProcessDefinitionId()));
            assertFalse(
                    engine.getRuntimeService()
                            .createProcessInstanceQuery()
                            .processInstanceId(instance.getId())
                            .singleResult()
                            .isSuspended());
            engine.getRuntimeService().suspendProcessInstanceById(instance.getId());
            assertThrows(
                    ProcessEngineException.class,
                    () -> engine.getTaskService().complete(first.getId()));
            assertEquals(2, query.count());
            engine.getRuntimeService().activateProcessInstanceById(instance.getId());
            engine.getTaskService().complete(first.getId());
            assertEquals(1, query.count());
            assertNotEquals("confirm", query.singleResult().getTaskDefinitionKey());
            engine.getTaskService().complete(query.singleResult().getId());
            assertEquals("confirm", query.singleResult().getTaskDefinitionKey());
            engine.getTaskService().complete(query.singleResult().getId());
            assertNull(
                    engine.getRuntimeService()
                            .createProcessInstanceQuery()
                            .processInstanceId(instance.getId())
                            .singleResult());
        } finally {
            engine.close();
        }
    }
}
