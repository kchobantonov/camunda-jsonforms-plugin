package com.github.kchobantonov.camunda.jsonforms.plugin;

import java.util.Set;

import org.camunda.bpm.cockpit.plugin.spi.impl.AbstractCockpitPlugin;

/** Mounts the same single-form element used by Tasklist in Cockpit runtime tabs. */
public class JsonFormsCockpitPlugin extends AbstractCockpitPlugin {
    @Override
    public Set<Class<?>> getResourceClasses() {
        return Set.of(JsonFormsCockpitPluginResource.class);
    }

    @Override
    public String getId() {
        return "jsonforms";
    }
}
