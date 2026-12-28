/*
 * Copyright 2013-2026 consulo.io
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.sylvanaar.idea.lua.lang.formatter;

import com.sylvanaar.idea.lua.LuaFileType;
import com.sylvanaar.idea.lua.lang.LuaLanguage;
import consulo.annotation.component.ExtensionImpl;
import consulo.language.Language;
import consulo.language.codeStyle.property.CodeStyleDescription;
import consulo.language.codeStyle.property.LanguageCodeStyleProvider;
import consulo.language.codeStyle.property.StandardCodeStyle;
import consulo.language.codeStyle.property.StandardCodeStylePages;
import consulo.language.codeStyle.property.StandardIndents;
import consulo.lua.localize.LuaLocalize;

/**
 * @author VISTALL
 * @since 2026-12-28
 */
@ExtensionImpl
public class LuaCodeStyleProvider implements LanguageCodeStyleProvider {
    @Override
    public Language getLanguage() {
        return LuaLanguage.INSTANCE;
    }

    @Override
    public void describe(CodeStyleDescription description) {
        description.indents(StandardIndents.SMART);
        description.page(StandardCodeStylePages.INDENTS).sample(LuaLocalize.codestyleSample(), LuaFileType.LUA_FILE_TYPE);

        description.page(StandardCodeStylePages.WRAPPING)
            .sample(LuaLocalize.codestyleWrapping(), LuaFileType.LUA_FILE_TYPE)
            .add(StandardCodeStyle.ALIGN_MULTILINE_BINARY_OPERATION);

        // asked by the actions which comment out code
        description.page(StandardCodeStylePages.CODE_GENERATION)
            .add(StandardCodeStyle.LINE_COMMENT_AT_FIRST_COLUMN, StandardCodeStyle.BLOCK_COMMENT_AT_FIRST_COLUMN);
    }
}
