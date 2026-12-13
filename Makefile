# Formats and lints the repository's own code: Java (Spotless with palantir-java-format, in both Gradle builds),
# GLSL and AGSL shaders (clang-format, with glslangValidator through scripts/check_shaders.py), shell scripts
# (shfmt and shellcheck) and Python (ruff). CI runs the same checks as `make lint`.
#
# Usage: make dev     installs the pinned ruff, shellcheck, shfmt and clang-format into tools/venv
#        make format  rewrites files in place
#        make lint    checks formatting and lint without changing anything (needs JAVA_HOME at JDK 17)

VENV    := tools/venv/bin
SHADERS := $(wildcard launcher/app/src/main/assets/*/*.frag launcher/app/src/main/assets/*/*.vert \
                      launcher/app/src/main/assets/*/*.agsl)
SHELL_FILES := $(wildcard scripts/*.sh scripts/*/*.sh launcher/*.sh tools/*.sh)
GRADLE  := ./gradlew --no-daemon -q

.PHONY: dev format lint format-java lint-java format-shaders lint-shaders format-shell lint-shell format-python lint-python

dev:
	$(VENV)/pip install -q -r scripts/requirements-dev.txt

format: format-java format-shaders format-shell format-python
lint: lint-java lint-shaders lint-shell lint-python

format-java:
	cd launcher && $(GRADLE) spotlessApply
	cd apps/weather && $(GRADLE) spotlessApply
lint-java:
	cd launcher && $(GRADLE) spotlessCheck
	cd apps/weather && $(GRADLE) spotlessCheck

# clang-format picks its language by extension and has none for shaders, so each is fed as C on standard input.
format-shaders:
	@for f in $(SHADERS); do $(VENV)/clang-format --assume-filename=shader.c < "$$f" > "$$f.fmt" && mv "$$f.fmt" "$$f"; done
lint-shaders:
	@for f in $(SHADERS); do $(VENV)/clang-format --assume-filename=shader.c < "$$f" | diff -u --label "$$f" "$$f" - || exit 1; done
	python3 scripts/check_shaders.py

format-shell:
	$(VENV)/shfmt -w -i 2 $(SHELL_FILES)
lint-shell:
	$(VENV)/shfmt -d -i 2 $(SHELL_FILES)
	$(VENV)/shellcheck -S warning $(SHELL_FILES)

format-python:
	$(VENV)/ruff format tools scripts
	$(VENV)/ruff check --fix tools scripts
lint-python:
	$(VENV)/ruff format --check tools scripts
	$(VENV)/ruff check tools scripts
