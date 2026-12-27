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

## Talk to your AI

Say **"Nova"** and your question, for example "Nova, how do I say thank you in Japanese?"
You see the answer on the lens and hear it. "Nova, translate" and "Nova, stop" work too.

- **It searches the web** for news, weather, prices and anything else that changes.
- **Hard questions go to a stronger model.** Say "Nova, think hard: ..." to ask for it yourself. That takes a little longer.
- **Is a part of the picture cut off?** Say "Nova, move up" or "Nova, move down". "Bigger", "smaller", "brighter" and "darker" work too.

This needs a Mac with [Claude Code](https://claude.com/claude-code) signed in, and it counts toward your Claude plan.
Nova cannot open or change anything on your computer. It answers, starts and stops the translation, and changes the picture on the lens. Anybody near you can ask it to.

## Can I use it on my glasses?

Not yet. The app for the glasses is written, and we are testing it on real ones now.
To hear when it is ready, press **Watch > Custom > Releases** at the top of this page.

## What comes next

- **Nova does things for you.** Today it answers. Next it opens, sends and starts things on your phone and computer.
- **Send more.** Pictures and progress, from your computer or phone.

## Want to help?

- **Have an idea or found a bug?** Open an issue.
- **Want to write code?** Read [how to contribute](CONTRIBUTING.md) first. It takes a minute.

## Good to know

- No ads and no tracking. What the microphone hears goes to the translation service you chose. What you ask Nova goes to Claude, which may search the web for it. Nothing goes anywhere else.
- **Nova listens for its name.** While the app is open, the microphone is on and the sound goes to the translation service, also when no captions show. That costs the same as translating, for as long as people talk near you. Switch it off in the settings on the lens.
- The temperature is from [Open-Meteo](https://open-meteo.com/) ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), rounded, free for non-commercial use). It only gets the name of your time zone's city, or the one you write into `~/.nova-glasses/city`.
- This project is not made by Rokid or connected to them.

Licence: [MIT](LICENSE). The font on the lens is [Atkinson Hyperlegible Next](core/src/main/resources/font/OFL.txt).
