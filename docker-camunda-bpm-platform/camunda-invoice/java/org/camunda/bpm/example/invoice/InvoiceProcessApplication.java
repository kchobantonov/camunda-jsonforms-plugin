package org.camunda.bpm.example.invoice;

import org.camunda.bpm.application.PostDeploy;
import org.camunda.bpm.application.ProcessApplication;
import org.camunda.bpm.application.impl.JakartaServletProcessApplication;
import org.camunda.bpm.engine.ProcessEngine;

/**
 * Keeps the shipped invoice app and demo users, without seeding processes through a form-less API.
 */
@ProcessApplication("Invoice App")
public class InvoiceProcessApplication extends JakartaServletProcessApplication {
    /**
     * Creates demo users after deployment when the identity provider permits local writes.
     *
     * @param engine process engine hosting the deployed invoice application
     */
    @PostDeploy
    public void createDemoUsers(ProcessEngine engine) {
        if (engine.getIdentityService().isReadOnly()) return;
        try {
            var helper =
                    getClass()
                            .getClassLoader()
                            .loadClass("org.camunda.bpm.example.invoice.InvoiceApplicationHelper");
            var createUsers = helper.getDeclaredMethod("createUsers", ProcessEngine.class);
            createUsers.setAccessible(true);
            createUsers.invoke(null, engine);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException(
                    "Cannot initialize the shipped invoice demo users", exception);
        }
    }
}
