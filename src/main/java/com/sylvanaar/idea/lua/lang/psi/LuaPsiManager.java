/*
 * Copyright 2011 Jon S Akhtar (Sylvanaar)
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
package com.sylvanaar.idea.lua.lang.psi;

import com.sylvanaar.idea.lua.lang.InferenceCapable;
import com.sylvanaar.idea.lua.lang.psi.expressions.LuaDeclarationExpression;
import com.sylvanaar.idea.lua.lang.psi.resolve.ResolveUtil;
import com.sylvanaar.idea.lua.lang.psi.util.LuaPsiUtils;
import com.sylvanaar.idea.lua.options.LuaApplicationSettings;
import com.sylvanaar.idea.lua.util.LuaAtomicNotNullLazyValue;
import com.sylvanaar.idea.lua.util.LuaFileUtil;
import consulo.application.Application;
import consulo.application.ReadAction;
import consulo.application.progress.*;
import consulo.application.util.concurrent.QueueProcessor;
import consulo.component.ProcessCanceledException;
import consulo.content.base.BinariesOrderRootType;
import consulo.language.file.FileViewProvider;
import consulo.language.psi.AnyPsiChangeListener;
import consulo.language.psi.PsiFile;
import consulo.language.psi.PsiManager;
import consulo.language.psi.scope.GlobalSearchScope;
import consulo.localize.LocalizeValue;
import consulo.logging.Logger;
import consulo.lua.localize.LuaLocalize;
import consulo.module.content.ProjectRootManager;
import consulo.module.content.layer.orderEntry.ModuleSourceOrderEntry;
import consulo.module.content.layer.orderEntry.OrderEntry;
import consulo.project.DumbService;
import consulo.project.Project;
import consulo.project.content.scope.ProjectScopes;
import consulo.project.startup.StartupManager;
import consulo.virtualFileSystem.VirtualFile;
import consulo.virtualFileSystem.util.PathsList;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * @author Jon S Akhtar
 * @since 2011-07-10
 */
public class LuaPsiManager {
    private static final Logger log = Logger.getInstance("Lua.LuaPsiManger");

    //    private static final NotNullLazyKey<LuaPsiManager, Project> INSTANCE_KEY = ServiceManager.createLazyKey(
    //            LuaPsiManager.class);

    private final LuaAtomicNotNullLazyValue<Future<Collection<LuaDeclarationExpression>>> filteredGlobalsCache =
            new LuaAtomicNotNullLazyValue<>() {
                @Nonnull
                @Override
                protected Future<Collection<LuaDeclarationExpression>> compute() {
                    return Application.get().executeOnPooledThread(new GlobalsCacheBuilder(myProject));
                }
            };

    private static final ArrayList<LuaDeclarationExpression> EMPTY_CACHE = new ArrayList<>();

    public Collection<LuaDeclarationExpression> getFilteredGlobalsCache() {
        try {
            Collection<LuaDeclarationExpression> cache = filteredGlobalsCache.getValue().get(1000, TimeUnit.MILLISECONDS);

            if (cache != null) {
                return cache;
            }
        }
        catch (InterruptedException | ExecutionException e) {
            log.info("exception creating globals cache", e);
        }
        catch (TimeoutException e) {
            log.info("The global cache is still processing");
        }
        catch (NullPointerException e) {
            log.info("Null cache");
        }

        filteredGlobalsCache.drop();
        return EMPTY_CACHE;
    }

    private final Project myProject;


    private QueueProcessor<InferenceCapable> inferenceQueueProcessor;

    private Set<InferenceCapable> work;

    public LuaPsiManager(Project project, StartupManager startupManager) {
        myProject = project;
        startupManager.registerPostStartupActivity(this::projectOpened);
    }

    private void reset() {
        filteredGlobalsCache.drop();
    }

    private void init(Project project) {
        log.debug("*** INIT ***");
        myProject.getMessageBus().connect(myProject)
                .subscribe(AnyPsiChangeListener.class, new AnyPsiChangeListener() {
                    @Override
                    public void beforePsiChanged(boolean isPhysical) {
                        //                         reset();
                    }

                    @Override
                    public void afterPsiChanged(boolean isPhysical) {
                    }
                });

        inferAllTheThings(project);
        inferenceQueueProcessor.start();
    }

    private void inferAllTheThings(Project project) {
        if (!isTypeInferenceEnabled()) {
            return;
        }
        ProjectRootManager m = ProjectRootManager.getInstance(project);
        PsiManager p = PsiManager.getInstance(project);

        ProgressManager.getInstance().run(new MyBackgroundableInferencer(project, m, p));
    }

    private void inferProjectFiles(Project project) {
        if (!isTypeInferenceEnabled()) {
            return;
        }
        ProjectRootManager m = ProjectRootManager.getInstance(project);
        PsiManager p = PsiManager.getInstance(project);

        ReadAction.run(() -> {
            PathsList pathsList = m.orderEntries().withoutSdk().withoutLibraries().sources().getPathsList();
            List<VirtualFile> virtualFiles = pathsList.getVirtualFiles();

            for (VirtualFile file : virtualFiles) {
                log.debug(file.getName());
            }
        });
    }

    public void queueInferences(InferenceCapable inference) {
        if (!isTypeInferenceEnabled()) {
            return;
        }

        synchronized (work) {
            if (work.contains(inference)) {
                log.debug("Already processing " + inference);
                return;
            }
            inferenceQueueProcessor.add(inference);
        }
    }

    public void queueInferences(Collection<InferenceCapable> inferences) {
        if (!isTypeInferenceEnabled()) {
            return;
        }

        synchronized (work) {
            for (InferenceCapable item : inferences) {
                if (work.contains(item)) {
                    log.debug("Already processing " + inferences);
                    continue;
                }
                inferenceQueueProcessor.add(item);
            }
        }
    }

    private static boolean isTypeInferenceEnabled() {
        if (Application.get().isUnitTestMode()) {
            return false;
        }
        return LuaApplicationSettings.getInstance().ENABLE_TYPE_INFERENCE;
    }

    public static LuaPsiManager getInstance(Project project) {
        return project.getComponent(LuaPsiManager.class);
        //        return INSTANCE_KEY.getValue(project);
    }

    public void projectOpened() {
        work = new LinkedHashSet<>();
        inferenceQueueProcessor = new QueueProcessor<>(new InferenceQueue(myProject), myProject.getDisposed(), false);

        StartupManager.getInstance(myProject)
            .runWhenProjectIsInitialized(() -> DumbService.getInstance(myProject).runWhenSmart(new InitRunnable()));
    }

    static class GlobalsCacheBuilder implements Callable<Collection<LuaDeclarationExpression>> {
        private final Project project;

        public GlobalsCacheBuilder(Project project) {
            this.project = project;
        }

        @Override
        public Collection<LuaDeclarationExpression> call() throws Exception {
            DumbService.getInstance(project).waitForSmartMode();
            return ReadAction.compute(() -> ResolveUtil.getFilteredGlobals(project, (GlobalSearchScope) ProjectScopes.getAllScope(project)));
        }
    }

    private class InferenceQueue implements Consumer<InferenceCapable> {
        private final Project project;

        public InferenceQueue(Project project) {
            assert project != null : "Project is null";

            this.project = project;
        }

        @Override
        public void accept(InferenceCapable element) {
            ProgressManager.checkCanceled();

            if (project.isDisposed()) {
                return;
            }
            if (DumbService.isDumb(project)) {
                log.debug("inference q not ready");
                DumbService.getInstance(project).waitForSmartMode();
            }

            ReadAction.run(() -> {
                try {
                    if (!element.isValid()) {
                        log.debug("invalid element ");
                        return;
                    }

                    if (LuaPsiUtils.hasDirectChildErrorElements(element)) {
                        log.debug("error in element " + element);
                        return;
                    }
                    log.debug("inference: " + element.toString());


                    element.inferTypes();
                }
                catch (ProcessCanceledException e) {
                    log.debug("Error Process Cancelled");
                }
                finally {
                    synchronized (work) {
                        if (element instanceof LuaPsiFile) {
                            fileCount.decrementAndGet();
                        }
                        work.remove(element);
                    }
                }

            });
        }
    }

    private AtomicInteger fileCount = new AtomicInteger(0);

    private class OrderEntryProcessor implements Predicate<OrderEntry> {
        private final PsiManager p;
        private final ProgressIndicator indicator;

        public OrderEntryProcessor(PsiManager p, @Nullable ProgressIndicator indicator) {
            this.indicator = indicator;
            this.p = p;
        }

        public OrderEntryProcessor(PsiManager p) {
            this(p, null);
        }

        @Override
        public boolean test(OrderEntry orderEntry) {
            log.debug("process " + orderEntry.getPresentableName());
            List<InferenceCapable> files = new ArrayList<>();
            for (VirtualFile f : orderEntry.getFiles(BinariesOrderRootType.ID)) {
                log.debug("process class " + f.getName());
                processRoot(files, f);
            }
            if (orderEntry instanceof ModuleSourceOrderEntry moduleSource) {
                for (VirtualFile f : moduleSource.getRootModel().getContentRoots()) {
                    log.debug("process source" + f.getName());
                    processRoot(files, f);
                }
            }

            fileCount.getAndAdd(files.size());
            queueInferences(files);
            log.debug("order entries processed");
            return true;
        }

        private void processRoot(List<InferenceCapable> files, VirtualFile f) {
            LuaFileUtil.iterateLuaFilesRecursively(f, fileOrDir -> {
                ProgressManager.checkCanceled();

                log.debug("process " + fileOrDir.getName());
                if (fileOrDir.isDirectory()) {
                    return true;
                }

                indicator.setText2(fileOrDir.getPresentableName());
                FileViewProvider viewProvider = p.findViewProvider(fileOrDir);
                if (viewProvider == null) {
                    return true;
                }

                PsiFile psiFile = viewProvider.getPsi(viewProvider.getBaseLanguage());
                if (!(psiFile instanceof InferenceCapable inferenceCapable)) {
                    return true;
                }

                indicator.setText2(fileOrDir.getName());
                log.debug("forcing inference for: " + fileOrDir.getName());

                files.add(inferenceCapable);

                return true;
            });
        }
    }

    private class InitRunnable implements Runnable {
        @Override
        public void run() {
            DumbService dumbService = DumbService.getInstance(myProject);
            if (dumbService.isDumb()) {
                dumbService.runWhenSmart(new InitRunnable());
            }
            else {
                init(myProject);
            }
        }
    }

    private class MyBackgroundableInferencer extends Task.Backgroundable {
        private final ProjectRootManager m;
        private final PsiManager p;

        public MyBackgroundableInferencer(Project project, ProjectRootManager m, PsiManager p) {
            super(project, LuaLocalize.inferrencerFirstRun(), true, PerformInBackgroundOption.DEAF);
            this.m = m;
            this.p = p;
        }

        @Override
        public void run(@Nonnull ProgressIndicator indicator) {
            ReadAction.run(() -> {
                indicator.setText(LuaLocalize.inferrencerFindingFiles());
                m.orderEntries().forEach(new OrderEntryProcessor(p, indicator));
                indicator.setText2(LocalizeValue.empty());
                indicator.setText(LuaLocalize.inferrencerWorking());
            });

            double max = fileCount.get();

            while (!inferenceQueueProcessor.isEmpty()) {
                try {
                    indicator.checkCanceled();
                    indicator.setFraction((max - fileCount.get()) / max);
                    Thread.sleep(100);
                }
                catch (ProcessCanceledException e) {
                    inferenceQueueProcessor.clear();
                    return;
                }
                catch (InterruptedException ignored) {
                    return;
                }
            }

            indicator.setFraction(1);
        }

        @Override
        public boolean shouldStartInBackground() {
            return true;
        }

        @Override
        public DumbModeAction getDumbModeAction() {
            return DumbModeAction.WAIT;
        }
    }
}
