#!/usr/bin/env bash
# Run from the repository root with a built CLI and JDK 17+, using Maven 3.9.x.
set -euo pipefail
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
spec=modules/openapi-generator/src/test/resources/3_0/java/issue_19009.yaml
sed -e '/additionalProperties: false/d' -e '/^    Test:$/a\      required: [type]' "$spec" > "$work/open.yaml"
# Reuse the probes with a circular oneOf whose children narrow the discriminator.
sed -e 's/anyOf:/oneOf:/' -e '/^        keyA:/i\        type: {type: string, enum: [A]}' \
    -e '/^        keyB:/i\        type: {type: string, enum: [B]}' "$work/open.yaml" > "$work/circular.yaml"
failed=0

check() {
    echo "Checking $*"
    local generator=$1 options=$2 probe=$3 mode=$4
    local input=${5:-$work/open.yaml} nullable=${6:-false}
    local project="$work/$generator-$options-$probe-$mode"
    local cli=(java -jar modules/openapi-generator-cli/target/openapi-generator-cli.jar)
    if [[ -n ${CLI:-} ]]; then cli=("$CLI"); fi
    "${cli[@]}" generate -g "$generator" -i "$input" -o "$project" \
        --global-property models,supportingFiles,modelTests=false,modelDocs=false \
        --model-package example.model \
        --additional-properties "anyOfRepresentation=$mode,requiredPropertiesInConstructor=false,openApiNullable=$nullable,useBeanValidation=false,$options"
    "${MVN:-mvn}" -B -ntp -q -f "$project/pom.xml" -DskipTests compile \
        org.apache.maven.plugins:maven-dependency-plugin:3.9.0:build-classpath -Dmdep.outputFile="$project/cp"
    local classpath="$project/target/classes:$(cat "$project/cp")"
    javac -proc:none -cp "$classpath" -d "$project" "$(dirname "$0")/$probe.java"
    # Report every failing representation even if the first probe fails.
    if ! java -cp "$project:$classpath" "$probe" "$mode"; then
        echo "Failed $generator $options $probe $mode" >&2
        failed=1
    fi
}

scalars=modules/openapi-generator/src/test/resources/3_0/java/oneof-primitives.yaml
for version in false true; do
    options="library=restclient,useJackson3=$version,useSpringBoot4=$version"
    check java "$options" ScalarOneOfProbe auto "$scalars" true
    check java "$options,useRecords=true" ScalarOneOfProbe wrapper "$scalars" false
done

for mode in wrapper interface inheritance oneof-class oneof-interface; do
    input=$work/open.yaml
    extra=""
    if [[ $mode == oneof-* ]]; then
        input=$work/circular.yaml
        extra=",useOneOfInterfaces=false"
        if [[ $mode == oneof-interface ]]; then extra=",useOneOfInterfaces=true"; fi
        mode=auto
    fi
    check java-helidon-client "library=se,helidonVersion=3.2.7,serializationLibrary=jsonb$extra" HelidonJsonbProbe "$mode" "$input"
    for library in native apache-httpclient jersey3 okhttp microprofile rest-assured webclient restclient resttemplate; do
        options="library=$library,serializationLibrary=jackson,useJackson3=true"
        case "$library" in
            microprofile) options+=",microprofileRestClientVersion=3.0" ;;
            webclient|restclient|resttemplate) options+=",useSpringBoot4=true" ;;
        esac
        check java "$options$extra" Jackson3Probe "$mode" "$input"
    done
    check java-micronaut-client "serializationLibrary=micronaut_serde_jackson,build=maven,configureAuth=false$extra" SerdeProbe "$mode" "$input"
done
exit "$failed"
