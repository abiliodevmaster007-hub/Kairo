        Path resDir = Path.of("").toAbsolutePath();
        while (resDir != null && !Files.isRegularFile(resDir.resolve("settings.gradle.kts"))) {
            resDir = resDir.getParent();
        }
        if (resDir != null) {
            resDir = resDir.resolve("examples/login-slice/src/main/res/kairo").normalize();
        } else {
            resDir = Path.of("").toAbsolutePath().resolve("examples/login-slice/src/main/res/kairo").normalize();
        }
