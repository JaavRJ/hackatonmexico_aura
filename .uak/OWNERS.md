# Shared-file owners

One writer per shared file. Others ask the owner with `uak msg ID --kind request`. Patterns are relative, with no spaces; directories end in `/`.
An owner is not a prerequisite for everyone: consumers work on published contracts and mocks. To transfer ownership, open a PR to main.

| Pattern | Owner task |
|---|---|
| server/requirements.txt | PAY-039 |
| server/app/main.py | PAY-039 |
| server/app/config.py | PAY-001 |
| server/app/db.py | PAY-001 |
| server/tests/conftest.py | PAY-001 |
| app/build.gradle.kts | PAY-001 |
| gradle/libs.versions.toml | PAY-001 |
| app/src/main/AndroidManifest.xml | PAY-001 |
| .uak/PROJECT.md | PAY-001 |
| server/app/schemas/ | PAY-037 |
| server/app/pey/base.py | PAY-002 |
| server/app/pey/fake.py | PAY-002 |
| server/tests/fixtures/ | PAY-002 |
| docs/contract/api.md | PAY-002 |
| app/src/main/java/com/aura/mvp/payments/api/ | PAY-037 |
| web/DESIGN.md | PAY-002 |
| server/app/payments/state.py | PAY-005 |
| app/src/main/java/com/aura/mvp/presentation/MainActivity.kt | PAY-010 |
| app/src/main/java/com/aura/mvp/engine/AuraContainer.kt | PAY-010 |
| app/src/main/java/com/aura/mvp/payments/PaymentsModule.kt | PAY-010 |
| app/src/main/java/com/aura/mvp/engine/local/IntentPrompt.kt | PAY-011 |
| .github/workflows/ | PAY-001 |
