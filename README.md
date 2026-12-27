# Nova Glasses

**A free, open source app for Rokid Glasses.**
Several people talk in a language you do not know. You read who says what, while they are still talking.

![Three people talk, the lens shows their words in English](docs/captions.png)

## Try it now

You do not need the glasses. The same picture runs in your browser.

1. Install Java 17.
2. Get the code and start it:

   ```
   git clone https://github.com/dagas19/nova-glasses.git
   cd nova-glasses
   ./gradlew :hub:run
   ```

3. Open http://127.0.0.1:8480 and press **Play a sample talk**.

**To translate real people**, you need a key from [Soniox](https://soniox.com). It costs about $0.18 for an hour of talk.
Make a file named `.env` in the project's folder with this line, then start again:

```
SONIOX_API_KEY=your key
```

**To send a text to the lens**, open a second terminal in the same folder:

```
cli/nova send "Dinner is ready"
```

## Can I use it on my glasses?

Not yet. The app for the glasses is written, and we are testing it on real ones now.
To hear when it is ready, press **Watch > Custom > Releases** at the top of this page.

## What comes next

- **Talk to your AI.** Ask out loud. Hear the answer and see it on the lens.
- **Send more.** Pictures and progress, from your computer or phone.

## Want to help?

- **Have an idea or found a bug?** Open an issue.
- **Want to write code?** Read [how to contribute](CONTRIBUTING.md) first. It takes a minute.

## Good to know

- No ads and no tracking. What the microphone hears goes to the translation service you chose, and nowhere else.
- This project is not made by Rokid or connected to them.

Licence: [MIT](LICENSE). The font on the lens is [Atkinson Hyperlegible Next](core/src/main/resources/font/OFL.txt).
