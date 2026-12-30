/*
 * Copyright 2026 OpenAPI-Generator Contributors (https://openapi-generator.tech)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.openapitools.codegen.languages;

import java.util.function.Predicate;

final class JavaIdentifiers {
    private JavaIdentifiers() {
    }

    /** Reserve the preferred name, or the first available suffix starting at 2. */
    static String uniqueName(String name, Predicate<String> reserve) {
        String candidate = name;
        for (int i = 2; !reserve.test(candidate); i++) {
            candidate = name + i;
        }
        return candidate;
    }
}
