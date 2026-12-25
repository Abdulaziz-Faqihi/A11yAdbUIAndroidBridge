# Contributing

Contributions to **A11yAdbUI Android Bridge** are welcome!

## Prerequisites

- JDK 21
- Android SDK (API 36)
- Python 3.11+ (for `test-client/`)

## Development Workflow

1. Create a focused branch for your change.
2. Follow the existing package structure (`protocol`, `transport`, `handler`, `apps`, `icons`, `device`, `service`).
3. Keep Protocol v1 backward compatible; document any contract changes in `docs/android-bridge-protocol-v1.md` and keep it in sync with the `A11yAdbUI` desktop repository.
4. Run all tests before opening a pull request:
   ```bash
   ./gradlew testDebugUnitTest lintDebug assembleDebug
   cd test-client && python -m unittest discover -s tests -t .
   ```
5. Preserve accessibility semantics in the Android UI (`heading`, `liveRegion`, localized English and Arabic strings).

## License

By contributing, you agree that your contributions will be licensed under the [GNU General Public License v3.0](LICENSE).
