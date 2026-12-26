# FoldCheck for Android

Does a fold run through your checkout button? This local command-line tool checks Android UI bounds against fold positions. Replay a saved Android UI hierarchy or inspect a screen on an authorized Android device with ADB. The offline example runs without an Android SDK or a connected phone.

For a website, use the [FoldCheck browser simulator](https://foldcheck.com/). This repository is for native Android screens.

## See the same button before and after

Use JDK 17 and Gradle 8.11.1. From the repository root, run the following in a POSIX shell. The first build downloads dependencies from Maven Central.

```sh
gradle test :cli:installDist
sh examples/check.sh
```

Both fixtures describe a 640 × 1200 px window with a vertical fold at x = 320. The same button moves to the left pane.

| Fixture | Button bounds on the x axis | Expected result | CLI exit |
| --- | --- | --- | --- |
| checkout.xml | 200 to 440 | SEAM | 1 |
| checkout-fixed.xml | 48 to 288 | clear | 0 |

The example script checks both results. To see the full JSON report for one fixture, run the command below. Exit 1 is expected for this example.

```sh
cli/build/install/foldcheck-app/bin/foldcheck-app \
  --package com.example.store --xml examples/checkout.xml \
  --density 2 --fold v:320:320
```

Use screen pixels for bounds and fold coordinates. A value such as `h:550:580` represents a horizontal band. Use `--flat` for a known flat display. Exit 2 means the evidence is incomplete or the input is invalid. Treat that as a reason to inspect the capture.

## Check your own screen

Use a device you are authorized to inspect. Enable USB debugging, approve your development computer, then open the page you want to inspect. Use the serial from `adb devices` and replace the package name.

```sh
adb devices
cli/build/install/foldcheck-app/bin/foldcheck-app \
  --serial emulator-5554 --package com.example.store
```

For more options, run the executable with `--help`. You can compare two captures after a posture change, check navigation or keyboard overlap, and inspect small touch targets. Some remediation messages are in Chinese. The checks report what the capture exposes. Custom drawing, hidden UI nodes and missing device information can leave gaps. Test interactions on the actual device before shipping.

## Privacy and scope

UI hierarchies and screenshots can contain personal data. Use a test account and keep captures out of source control. The CLI processes inputs locally. This distribution contains the Java checker, CLI, unit tests and synthetic examples. The Android demo apps and automatic source rewriting tools are outside this release.

## License

[MIT](LICENSE). The CLI uses Gson, and the tests use JUnit. Their licenses remain with the respective projects.
