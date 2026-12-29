/*
 * Copyright 2010 Jon S Akhtar (Sylvanaar)
 *
 *   Licensed under the Apache License, Version 2.0 (the "License");
 *   you may not use this file except in compliance with the License.
 *   You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 *   Unless required by applicable law or agreed to in writing, software
 *   distributed under the License is distributed on an "AS IS" BASIS,
 *   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *   See the License for the specific language governing permissions and
 *   limitations under the License.
 */

package com.sylvanaar.idea.lua.options;

import consulo.annotation.component.ExtensionImpl;
import consulo.configurable.ApplicationConfigurable;
import consulo.configurable.SimpleConfigurableByProperties;
import consulo.configurable.StandardConfigurableIds;
import consulo.disposer.Disposable;
import consulo.language.psi.PsiManager;
import consulo.localize.LocalizeValue;
import consulo.lua.localize.LuaLocalize;
import consulo.project.Project;
import consulo.project.ProjectManager;
import consulo.ui.CheckBox;
import consulo.ui.Component;
import consulo.ui.annotation.RequiredUIAccess;
import consulo.ui.layout.VerticalLayout;
import jakarta.inject.Inject;
import jakarta.inject.Provider;

/**
 * @author Jon S Akhtar
 * @since 2010-04-20
 */
@ExtensionImpl
public class LuaOptionsPanel extends SimpleConfigurableByProperties implements ApplicationConfigurable {
    private final Provider<LuaApplicationSettings> mySettings;
    private final Provider<ProjectManager> myProjectManager;

    @Inject
    public LuaOptionsPanel(Provider<LuaApplicationSettings> settings, Provider<ProjectManager> projectManager) {
        mySettings = settings;
        myProjectManager = projectManager;
    }

    @Override
    public String getId() {
        return "lua";
    }

    @Override
    public String getParentId() {
        return StandardConfigurableIds.EDITOR_GROUP;
    }

    @Override
    public LocalizeValue getDisplayName() {
        return LuaLocalize.optionsDisplayName();
    }

    @Override
    @RequiredUIAccess
    protected Component createLayout(PropertyBuilder propertyBuilder, Disposable uiDisposable) {
        LuaApplicationSettings settings = mySettings.get();

        VerticalLayout layout = VerticalLayout.create();

        CheckBox additionalCompletions = CheckBox.create(LuaLocalize.optionsAdditionalCompletions());
        propertyBuilder.add(
            additionalCompletions,
            () -> settings.INCLUDE_ALL_FIELDS_IN_COMPLETIONS,
            value -> settings.INCLUDE_ALL_FIELDS_IN_COMPLETIONS = value
        );
        layout.add(additionalCompletions);

        CheckBox typeInference = CheckBox.create(LuaLocalize.optionsEnableTypeInference());
        propertyBuilder.add(typeInference, () -> settings.ENABLE_TYPE_INFERENCE, value -> settings.ENABLE_TYPE_INFERENCE = value);
        layout.add(typeInference);

        return layout;
    }

    @Override
    protected void afterApply() {
        // the resolve results depend on the type inference
        for (Project project : myProjectManager.get().getOpenProjects()) {
            PsiManager.getInstance(project).dropResolveCaches();
        }
    }
}
