# Contributing

Pull requests are welcome. Every one is reviewed by a maintainer before it is merged.

## Before you start

- Small fix: just open the pull request.
- New feature or a big change: open an issue first, so nobody builds something that will not fit.

## Check your change

Java 17 needed. `./gradlew build` runs every check: tests, Android lint and the build.
Without an Android kit it leaves out the glasses app and still checks the rest. `./gradlew :hub:run` starts the hub.

To try the app on your own glasses, run `./gradlew :hub:run --args=--glasses` once **before** you build it.
It opens port 8481 to your network and writes `pairing.properties`, which the build puts into your app.
That app opens your hub, so never share it or the file.

## What a good pull request has

- One topic, as small as it can be.
- What changes for the person wearing the glasses, in a sentence or two.
- How you tested it, and whether that was on real glasses (say which model).
- For anything that runs often, streams or lights the display: the effect on speed and battery, measured if you can.

## What is not merged

- Keys, tokens, addresses or recordings of people, even in tests.
- Code copied from a project whose licence does not allow it. If you reuse code, name the source and its licence.
- Tracking, ads, or anything that sends data somewhere without the wearer choosing it.

By contributing you agree that your work is released under the MIT licence of this project.
