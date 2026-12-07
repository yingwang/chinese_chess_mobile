# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [2.6.4] - 2026-12-07

### Changed
- Every list opens as a sheet that rises from the bottom, in the style chosen for all the owner's apps (乙 · 圆角卡片, no dots, no icons): a paper panel with rounded top corners and a grip over a dimmed screen, its title in Jade Chess Kai, and one rounded white card for each item, the name on the left and, where the app knows it, its value on the right in jade. A chosen item is its whole card filled with jade, in white. A tap on the dim, Back, or the grip and title pulled down close it. By night the panel and cards are the review card's ink jade. The text follows the system's font size, every card is at least 44 dp high, and a list taller than the screen scrolls under its title (`ui/ChessSheet.kt`, the `sheet_*` colours in both palettes)
- More: 新游戏 shows the game on the board (人机 · 新手, 挑战 · 中级, 双人, 联机 · room...), 复盘 what it holds (评测 · 回放; nothing while an online game is played, when it holds only the export), 战绩 排行榜, and 设置 the sound (音效 开 or 关). Resign is still there during an online game
- New game (titled 新游戏): 执红先手 and 执黑后手 against the computer, 双人对弈 on one phone, 电脑对电脑 to watch, 残局练习 with the number of studies from the old manuals (古谱 30 局), and 和朋友联机 by room code
- The level (titled 电脑难度): eight cards with a few words each on the right (常常失误 ... 引擎全力), the chosen one filled; under them 挑战模式 with its switch, and its explanation is no longer printed under it: a small ? after the name opens it in a bubble, and any tap closes it. The buttons are 取消 and 开始. A screen reader still reads each level's longer line
- 战绩 is a sheet as well: a card each for 等级, 积分, 对局 (N 局), 胜负平 (N 胜 N 负 N 平) and 胜率, the player's own on the right in jade, with 排行榜 (a pale pill, opening the leaderboard and signing in to Play Games as before) and 关闭 under them. 关于 keeps its dialog: it is a few lines of prose, not a list
- 复盘 and 设置 open as sheets too: 本局评测 shows the review card's total once the game has been reviewed; 音效 开/关, 形势分 显示/隐藏, the theme by name and the version are on the right of Settings' cards, which change the same things as before. The theme picker, playing a friend (create or join), the side to play and the endgame studies (each with its book under its name and its mate on the right, ✓ once solved) are sheets as well; dialogs that ask or tell something are unchanged
- The evaluation bar's label says how the position stands in a player's words instead of the reading in pawns (红优 0.3): 均势 under 0.35 of a pawn either way (so the opening position's +0.3 is 均势), then 红方稍好 to 1, 红方占优 to 2.5, 红方大优 to 5 and 红方胜势 beyond, black likewise; a mate the engine sees within three moves is 红方两步杀 and so on, a longer one 胜势 as before. In English: Even, Red slightly better, Red better, Red much better, Red winning, Red mates in N. The review panel's lines, which used the same label, use the same words. Once the game is over the label gives its result, 红方胜, 黑方胜 or 和棋 (Red wins, Black wins, Draw), and the bar is all the winner's, or level for a draw, whether it ended in mate, 困毙, a ruling on a repeated position, a resignation or the room's result online, and on the final position of a replay of it; after a mate it used to keep the reading of the position before the mating move, 红方一步杀. The label keeps a place as wide as its widest wording in the language and font size, so the bar does not change length as the words change, and the row keeps its height as before (`EvalWords.kt`)
- 本局评测 is shown whenever a game with a review is opened in 复盘: as soon as the review is done, for a game still being played as for a finished one, and every time the review or the replay of a reviewed game is opened again, not only once when a finished game's review comes in. It still waits for the end of a game to be closed, and a tap or Back still closes it
- Jade Chess Kai carries the 25 characters more that the sheets' titles need, from the same LXGW WenKai 1.522; the glyphs it had are unchanged

### Fixed
- The preview build is called 象棋 预览 on a Chinese phone too; since 2.6.2 it showed the store app's name there


### Changed
- The launcher icon is the store's: an ivory 帥 on a jade ground with ink-wash hills

### Added
- 本局评测, the review card. It comes up when the review of a finished game is done (once, when Review is opened again for a game reviewed before it ended, by a resignation say), and from Review at any time (the review is run first if there is none yet). It scores the player's own moves: a total in a ring, and five scores from 0 to 100 on a radar, for the opening (the first ten rounds from the usual start), the middlegame, the endgame (once half the chariots, horses and cannons are gone, a chariot counting two), speed (速度) and technique (技巧). Each move has an accuracy from 100 down to 0, by what it gave away between the engine's reading before it and the reading after it. That is counted in centipawns on a scale that is linear near a level game and logarithmic far from one, not as a share of the game on the evaluation bar's curve, which flattens once a side is behind: a piece hung when already behind still costs, and a wobble in a won game costs little. From a level position a move that loses 15 centipawns scores 82, 30 scores 54, a pawn (50) 31 and a horse (340) under 1. The first 8 are not counted (two shallow searches may disagree by that much), a move that seems to gain makes up for nothing another move lost, and a move the deeper search confirmed as a mistake scores 50 at most, a blunder 20. The total, and the score of a phase, is halfway between the mean and the harmonic mean of its moves' accuracies (each counted as 10 at least in the harmonic mean), so a few moves that threw the game away are not lost among the many that did not. Speed is how fast the player moved: the time their side used in the game, divided by the number of moves they made, scored or not, is the average time a move, and the score is 100 halved for every 45 seconds of it, so 5 seconds a move gives about 93, 10 gives 86, 20 gives 73, 30 gives 63 and 60 gives 40. It says nothing of how good the moves were, and it does not enter the total. Technique is how often the move played was the engine's first choice, among the scored moves played where there was more than one legal move; six times in ten is 100, because a stronger engine's own moves are the review's first choice only 55 to 66 times in 100 on simulated games, and moves made at random about 5. Moves made in a game won before and after them (1000 centipawns up or more) or dead lost before and after (2000 down or more) are not scored; throwing a won game away or walking into a mate is. The rule was set on 39 simulated games read by the same engine: a player moving at random scores 21 to 54, a club-like one 57 to 76, one who gives a piece away once and plays well otherwise 73 to 90, and the engine itself 98 to 100. An endgame study is judged by its mate instead: its moves score 100 up to the one that let the mate go past the moves left, which scores 0 and is its one blunder, and the moves after that one are not scored; technique is worked out from those moves as in a game, the move that lost it counting as one where the engine's move was not found, and speed from the time and the moves made as in a game. A move played as a hint said is scored like any other. Every phase has a score from the game's own moves: a game that lacks a phase is cut in three by the order its moves were played in, so one that ended before an endgame was reached has its last third as its ending, and one from a set position its first third as its opening. Only an axis that still has no score of its own takes the total as its score, drawn in a quieter colour, so the radar is always a five-cornered shape: a phase not reached in a game with fewer than three scored moves, the opening and middlegame of an endgame study, technique when no position counted for it, and speed when the time the player used is not known. The total is not the mean of the axes: it is the same kind of score over all the player's scored moves, each move once, and speed has no part in it. Under the radar are the good moves (the engine's own move in a position that asked something), and the mistakes and blunders the deeper search confirmed (in a study, the move that lost it). Against the AI, in an endgame study and online the player's side is scored; a game between two players at one phone, or two AIs, has no card. Drawn in code in the day and night palettes (`ai/ReviewScore.kt`, `ui/ReviewCardView.kt`)
- Jade Chess Kai carries the four characters of the card's title, 本局评测, taken from the same LXGW WenKai 1.522; the glyphs it had are unchanged
- Mates and openings by name. A mate with a traditional name is called by it, told from the final position (马后炮, 重炮, 卧槽马, 双车错, 铁门栓 and eight more), in the game-over message and on the review's last line, where other mates still say 将死; the review card's second line names the opening, from red's first move and black's first replies (中炮对屏风马, 顺炮, 仙人指路对卒底炮 and others), and the mate (`ai/MatePatterns.kt`, `ai/OpeningNames.kt`)
- The end of a game is shown over the board instead of in a dialog. A mate with a traditional name is announced first (青绿飞白): a pine-ink brushstroke with blue-green mountains sweeps across the river from the left, the name rises into it in gold Kai, and after a moment both dissolve, about two and a half seconds in all. Then the result (天光云影): the top of the screen above the board becomes a sky over mountains, dawn for a win, moonlit mist for a loss and a sea of cloud for a draw, with the title (你赢了, 你输了, 和棋; with two players at one phone or two AIs, the winning side, 红方获胜) and the reason under it (the mate's name, 将死, 困毙, 长将判负, 三次重复局面...) in Kai; the screen takes a light tint of that sky; and a frosted dock rises over the move strip under the board with the dialog's buttons as small pills, Close, Review and Play again, the last one solid in cinnabar, pine ink or celadon. The board stays in sight throughout: the sky fades out just above its top rank, and the stroke is gone before the result comes. Everything the dialog said is still said: the rating change or the unrated note under the reason in a challenge game, the room's result and Leave in an online game, a study's message with Next, Try again and Solution. Close, Back or a tap off the dock goes back to the board; a tap while the name shows moves on to the result. Without system animations the result is shown at once, at rest; a change of theme, font size or language rebuilds it at rest; the app going to the background finishes it. A review card that comes up while it is shown waits for it to be closed. By night the sky is dimmed and the words over it are light. It has its own sounds in place of the game-over beep, played once each and in step with the pictures: a loaded brush across xuan paper as the stroke sweeps in, and a guqin gesture for a win, a loss or a draw as the sky begins to open (at once when it opens at rest; none when it is rebuilt or found again on coming back). They are sound effects like the moves: off when the sound is off, and the music is neither paused nor lowered for them. Resigning a challenge or an online game, which shows no presentation, plays the one for a loss (`ui/EndingOverlay.kt`, `ui/EndingTimeline.kt`, `ui/EndingCues.kt`, `ui/EndingPalette.kt`; the paintings are WebP in `drawable-nodpi`, about 320 KB together, the sounds Ogg Vorbis in `raw`, 74 KB)
- Jade Chess Kai carries the 177 characters more that the end of a game draws in it: the mates' names, the titles, reasons and buttons, and the endgame studies' names for a study's message, taken from the same LXGW WenKai 1.522; the glyphs it had are unchanged

## [2.6.2] - 2026-12-06

### Changed
- An unfinished game is put back on the board at launch, with no "Continue game" question; New game, in More, starts afresh. A save that cannot be read, or whose moves do not fit its starting position, is dropped for a new game
- Giving up a challenge game the player has moved in counts as a loss: the question before a new game says so, and the game is resigned and rated before the new one starts. Practice games, games the fallback engine played in and games not yet moved in are given up uncounted
- English is the default language; Simplified Chinese moves to values-zh, with a verbatim copy for Traditional Chinese systems so they keep Chinese
- Hints are drawn as the suggestion arrow, with the move in the status line, instead of a snackbar over the buttons
- A move is made when the finger lifts on the same point; sliding away or a cancelled gesture drops it
- Against the AI the end of a game says won or lost, and why, including mate
- The review panel hides the status and evaluation rows, so the board is larger; Back leaves a replay; playing Black against the AI turns the board round
- File labels are larger and clear of the corner frets; the game-over, hint and dialog buttons are no longer in capitals in English
- New jade 帥 icon

### Fixed
- Portrait lock restored (lost in a2f59ce)
- Cancelling the level dialog no longer changes the game on the board; a new game started from a replay closes the replay first
- AI vs AI pauses in the background; the thinking animation no longer piles up
- Replay bar buttons are tappable over their full height
- A game with a move from the fallback engine is not rated
- Online: a finished room is deleted only when the opponent has left; a cold start into a finished room shows the final position and result
- Font size, locale and keyboard changes no longer recreate the screen and lose a finished game or a review
- Background music stays off while other audio plays and pauses when headphones are unplugged
- The fallback search keeps to its time limit and does not store interrupted results

## [2.6.1] - 2026-11-21

### Fixed
- Undo takes back one move or two according to who made the last one, lets the AI move when the turn it leaves is the AI's, and says so when there is nothing to take back (only the AI's opening move on the board)
- A finished local game takes no further moves in any mode. The status line and the exported record carry the result of a repeated position, and a failed endgame study says so; the status line is refreshed when the game-over dialog opens, so a game ended by repetition no longer leaves a side highlighted
- A finished game is no longer offered for resuming. The saved game is deleted as soon as a result is announced, also when the AI's last move lands after the app has gone to the background, and when a new game from the menu replaces it, so a rated result cannot be counted a second time. The save now records whether it was a challenge game
- An AI move searched for one game can no longer be played into the next: the game and the side to move are checked before the search starts and again before the move is applied, and the AI vs AI chain ends when a new game, a replay or an undo comes in between. This was reachable by watching AI vs AI, opening a replay and then starting an endgame study
- Hint and AI searches are counted, and stopped by a new game, an undo, a review or the player's own move; a hint that arrives late is discarded. A stop sent before a search's `go` is held and sent right after it instead of leaking into the next search
- The engine no longer takes the app down with it. A broken pipe or a closed stream ends the search with no result, the dead engine is replaced, and after two losses, or when the engine cannot be started at all, the built-in engine plays for the rest of the session. The network file is unpacked again when its size differs from the one shipped, to a temporary file first and only when there is room for it. An engine whose start finishes after the screen is gone is closed
- Undo and Hint do nothing during a plain replay, and engine arrows are drawn only on the game the review was made for
- Online: when the two players had announced different results, the room's result replaces the local one. Rejoining a saved room can no longer overlap with opening another, and a network error while looking for one's seat is reported as a network error instead of a full room
- Android backup leaves out the 51 MB engine network, which had put the whole backup over the 25 MB limit so that nothing was backed up

## [2.6.0] - 2026-11-14

### Added
- 弈林榜 (Hall of Masters), a leaderboard on Google Play Games for the challenge rating. Play Games starts with the app and signs the player in on its own; the rating is posted after each rated game and whenever the app comes back, never before the first rated game. Offline, or without a Play Games profile, the game carries on and the rating is posted later. The board opens from the Record dialog
- The privacy policy says what the leaderboard sends and where

### Changed
- More has four items: New game, Review, Record and Settings, plus Resign while an online game is being played. Playing a friend online and the AI level are reached from New game (the level is asked when a game against the AI starts, with the challenge switch); Review holds the evaluation graph, replay and export; Settings holds sound, the evaluation display, theme and About. The group headings are gone
- 我的战绩 is called 战绩

## [2.5.2] - 2026-10-14

### Changed
- A position that occurs a third time is judged by the rules of repetition instead of by whether the side to move happens to be in check at that moment. The moves of the cycle between the previous occurrence and this one are classified: a check gives check; a chase creates a new attack, by any piece but the general or a soldier, on an opponent piece that is not the general nor a soldier still on its own side of the river, which is either unprotected or worth more than the attacker (chariot above horse and cannon, which rank alike, above the rest); attacking a protected piece of equal or lower value offers an exchange and is no chase. A side that checked with every move loses by 长将; one that checked or chased with every move, some of each, loses the same way; one that chased with every move loses by 长捉, the same piece or different ones; check outranks chase, and when both sides did the same the game is a draw by repetition. The classifier is `Repetition.kt`; the shared cases in `app/src/test/resources/repetition-cases.json` are the same file the web version runs, so both judge alike
- The AI never repeats a position a third time when the rules would give it the loss (it looks for another move, a fresh one first), still avoids a drawn repetition while it has a fresh move, and takes a repetition that the opponent's perpetual check or chase makes a win
- Online, a perpetual chase is written as `perpetualChase` with its winner; the web version writes and reads the same. A result type this version does not know, from a newer one, is read as a draw with no winner so the game still ends. A phone on 2.5.1 ignores a `perpetualChase` written by the other side and shows its own verdict for the repeated position instead (a draw, or a perpetual check if its general was in check at the moment of repetition), so during the changeover the two sides can disagree; both sides on 2.5.2 or the current web page agree

## [2.5.1] - 2026-10-11

### Changed
- A calmer screen: More is grouped under 开始对局 / 棋局工具 / 设置; text is sans-serif except the title; cards and buttons have no outlines. In an online game the hint and undo buttons are hidden and a Leave button sits at the top right; resign stays in More
- Stalemate (困毙: not in check, no legal move) loses for the side that cannot move, as the rules of xiangqi have it; it was scored a draw. The game-over dialog says so and names the winner, and the result counts as a win or a loss for the rating, an endgame study, the exported record and the review. The fallback engine scores it like mate
- Online, a stalemate is written with its winner (the web version does the same); one from an older version without a winner is read as a loss for the side to move on the final position

### Fixed
- Online, a move the database turned down was never taken back once it had ended the game (a mating move, say): the board stayed on a finished position the room did not have. The board is now rebuilt from the room's moves whenever the two disagree, finished or not, and the game goes on if the rebuilt position is not over, unless the room already holds a result (the friend resigned first). The result of a game this player's own move ended is written only once the database has taken that move
- Online, if the friend dropped between taking the seat and starting the game, the room was playing but had no start time, and the clocks never ran. When the start time is still missing a few seconds after both seats are taken, either player now writes it with the status; a joiner whose own start is then turned down carries on in the game instead of reporting an error

## [2.5.0] - 2026-10-10

### Added
- Play a friend online (和朋友联机), in More and in the New game list: create a room as red, black or a random side and send its six-character code with the share sheet, or join a room by typing its code. Rooms are shared with the web version, so a phone can play a browser and the other way round. The board turns round when you play black; you move only your own pieces; there is no engine, no hint and no take-back while the game is on. The hint and undo buttons become Resign and Leave; leaving a game still being played resigns it
- Each side's clock in an online game comes from the server's time of every move, so both players see the same times
- The friend's card says whether they are online, and the status line says so too when they are not; a lost connection shows as reconnecting
- The app lets go of the connection while it is out of sight and picks the game up again when it is back, also after its process was ended: it goes straight back to the room
- After an online game it can be reviewed with the engine like any other

### Changed
- The app now asks for network access (INTERNET, ACCESS_NETWORK_STATE), used only by online play; everything else still works offline
- The privacy policy (PRIVACY_POLICY.md and .html, the short version, the site, which now carries it as privacy.html, and the README) and the store listings no longer call the app completely offline: they say what an online game stores in Firebase, who can read it, when a room is deleted and how to ask for one to be deleted

## [2.4.8] - 2026-10-10

### Changed
- Each side has its own clock in its card, beside the round, instead of one clock for the whole game in the middle. Only the side to move is charged, the AI's thinking included; the running clock is in the accent and bold, the other quieter. No time limits
- The exported record gives each side's time and the total

### Fixed
- The game clock kept running while the app was in the background and jumped when it came back, yet after the app was closed and the game resumed it carried on from the saved time without the gap. The clocks now stop whenever the app is out of sight and pick up exactly where they were, they stop when the game ends and during a replay or review, and both are saved with the game. They count on the phone's monotonic clock, so changing the time of day cannot move them
- Taking a move back rewinds the position, not the clocks: time spent stays with the side that spent it, so nothing is given back twice and nothing counted twice
- A game saved by an earlier version, which kept only one total, resumes with both clocks at zero

## [2.4.7] - 2026-10-04

### Changed
- The dark theme is smoky ink grey with moon-white text and pale gold lines instead of night green, and its pieces are a warmer white
- The app opens dark unless the player picks otherwise in 界面主题; it no longer follows the system by default, since the app has always been dark

### Fixed
- The board shifted at the start of a game: with the evaluation shown, its number was gone until the first reading arrived, and the row grew when it did; the captured-pieces line was a little taller with text in it, and taller still once it wrapped. The number now keeps its place, and the captured line is one line of fixed height whose text shrinks as captures mount up
- On the dark board the legal-move dots were dark brown and could hardly be seen. The move dots, capture marks and selection ring now take their colours from the theme: light dots, a red capture mark and a saturated gold selection ring at night, the old colours by day; the selection ring is thicker in both

## [2.4.6] - 2026-10-04

### Fixed
- The AI could sit on 思考中 without ever moving: a move made while the engine was still starting cancelled the start half way, which left a 230 MB engine process running and started another, and on a loaded phone the next search waited behind them. The engine start now runs to the end whoever asked for it
- After a take-back the last-move marks stayed on the move that was taken back

## [2.4.5] - 2026-10-04

### Added
- A dark theme, 墨玉夜山: the ink landscape tinted night green, a dark jade board with gold lines, and the same light pieces with cinnabar and ink characters
- 界面主题 in 更多: light, dark, or following the system (the default). Switching keeps the game, a review in progress and the AI's thinking; the activity rebuilds its views itself instead of restarting

## [2.4.4] - 2026-10-04

### Fixed
- Leaving a replay left the last-move marks on the move the replay stopped on, and resuming a saved game showed none; both now mark the game's last move

## [2.4.3] - 2026-10-04

### Changed
- A new look, 青玉: moon-white paper and an ink-wash landscape behind a pale jade board with faint mineral veins and a champagne-gold inlay; panels and cards are lit from above; the system bars are light
- Pieces are flat jade and cream discs with the characters in cinnabar red and ink black; the pieces, the river and a page title (对弈, or 复盘 in a review) are set in a Kai subset of LXGW WenKai (SIL OFL 1.1, renamed Jade Chess Kai; licence in `assets/licenses/`)
- New game has moved from the bottom bar into 更多, as its first item
- The background bamboo is kept faint so it does not sit under the status bar

## [2.4.2] - 2026-10-04

### Added
- The game is analysed while it is played: while the player thinks, the engine looks at the positions so far at depth 12, newest first, so a review afterwards is mostly ready and deeper. The AI's turn, a hint, a replay and leaving the app stop the search in hand at once
- In a review, the position the player stops on gets a two-second look, as a hint does, and its move replaces the shallow one (marked as the longer look)

### Changed
- Mistakes and blunders are named only when a depth-12 search before and after the move agrees; other moves get the engine's move, not a verdict. 最佳 and 缓着 are gone
- The review shows how many positions it has searched, and checked
- Leaving a review stops its analysis, and the analysis takes the engine one position at a time, so a game picked up again never waits for a whole review
- 上一处失误 / 下一处失误 in the review panel jump between the marked moves
- Captured pieces are listed on each card as one line of text grouped by kind (車×2  炮  卒×3), in the colour of the side they belonged to
- A review of a game still in progress ends on 当前局面 rather than 终局

## [2.4.1] - 2026-10-03

### Changed
- The review is a panel under the board instead of a dialog: drag along the graph to step through the game, or use the replay buttons; the bottom bar steps aside while it is open
- Every position in the review shows the engine's move as an arrow, and the line above the graph names the move played, judges it (best, inaccuracy, mistake, blunder) and gives the engine's choice when it differed
- The graph is drawn in pawns on a scale that fits the game, labelled 红+5 / 0 / 黑+5; mistakes and blunders are coloured on the curve with a dot where they were played
- The costliest move is the one that lost the most of the player's winning chances, not the most centipawns, so moves played after the game was already lost are no longer picked
- The header cards drop the 已吃子 label and wrap captured pieces onto two rows, so all sixteen fit

### Fixed
- A replayed position kept the last-move marks at the start and a piece selected before the replay
- The suggestion arrow and the mistake note stayed on screen while stepping through other moves
- An AI move in flight, or an AI-vs-AI game, went on while the game was being replayed

## [2.4.0] - 2026-10-03

### Added
- Two levels below 初级, 新手 and 入门, for people who have just learnt the moves: the engine looks at its six best moves and picks among them by a weighted draw (never missing a mate or walking into one), which beat 初级 in 0% and 13% of 30 calibration games
- On first launch the app asks how well you play and starts at 初级 unless told otherwise; it used to start everyone at 专业
- Practice and challenge modes: challenge games count towards the rating and allow no hints or take-backs, practice games allow both and leave the rating alone
- After a game: play again, or review it as a graph of how the position went, with the player's costliest move marked and the better move drawn on the board; tapping the graph opens the replay at that move
- An English interface (`values-en`), with moves written in WXF notation (C2=5, H8+7); the pieces keep their characters
- Thirty endgame studies from the classical manuals (适情雅趣, 烂柯神机, 梦入神机, 韬略元机, 橘中秘), mates in 2 to 12, each verified by Pikafish and by a unit test that plays the solution to mate under the app's rules; a study has a move limit, can be retried or shown solved, is ticked once solved and is saved like any game (see `ENDGAMES.md`)
- Unit tests for FEN, both notations, the weak levels and every endgame solution

### Changed
- The running evaluation is hidden by default and can be shown from 更多; when shown it is one reading next to the bar
- Replay runs from a bar under the board instead of a dialog; the move strip shows the latest round with the full list a tap away
- The header cards show the pieces each side has taken under 已吃子; the board is quieter, the last move is marked with corner brackets and the selection with a ring
- New game is drawn quieter than the other buttons and asks before ending an unfinished game
- The header counts rounds, as the move strip and the exported record do, instead of single moves

### Removed
- The eight hand-made endgame positions: seven of them were not legal positions

### Fixed
- Item names in the level and endgame lists were near-black on the dark dialog

## [2.3.2] - 2026-09-07

### Changed
- The AI no longer walks a piece back and forth: a move that revisits a position or reverses its own last move is re-searched with those moves excluded, and the alternative is played when it is within 60 cp (never giving up or walking into a mate); a third occurrence of a position is avoided regardless
- Mates farther than three moves away show as 胜势/败势 instead of the count, so the evaluation does not give the tactic away

## [2.3.1] - 2026-09-07

### Added
- Engine evaluation replaces the material count: each card shows the position from its own side in pawns (or moves to mate), and a bar above the board shows red's share; the score comes from Pikafish's search (a quick depth-10 look after moves it did not search itself). Without the engine the material count stands in.

## [2.3.0] - 2026-09-07

### Changed
- New look: a slate ground with celadon accents, one card per side in the header (role, score, captured pieces, whose move it is), a status pill, and an icon bar at the bottom; every colour lives in `values/colors.xml`
- The board is now drawn in code: framed honey-coloured wood with a light grain, double border, position marks and file numbers; the walnut photograph (and the AI-generated logo baked into its corner) is gone
- The AI never answers instantly any more; each of its moves takes at least 0.9 s so the reply is visible
- Hint marks the move on the board and shows a snackbar instead of a dialog covering the board
- Move list fills the space between the board and the buttons instead of a fixed 100dp
- AI difficulty can be changed from 更多 without going through a new game
- All user-facing text moved from Kotlin into `strings.xml`
- Release signing reads `keystore.properties` or environment variables; the passwords are no longer in `build.gradle.kts`

### Fixed
- Chinese notation: diagonal pieces (馬, 相/象, 仕/士) name the destination file after 进/退, and two pieces of a kind on one file are written 前/后
- Avoiding a threefold repetition re-runs the engine with the repeating moves excluded instead of playing the first legal move it finds
- Endgame studies are no longer auto-saved; resuming one replayed its moves onto the standard opening
- Resuming a saved game keeps its difficulty and its clock instead of resetting both
- Mute is remembered across launches
- One audio manager instead of two loading the same samples; the dead options menu is removed

## [1.1.0] - 2025-11-16

### Added
- Opening book with classic Chinese chess openings (center cannon, horse openings, etc.)
- Dashed border indicators for all legal move destinations
- Enhanced visual feedback for selected pieces with outer glow effect
- Time display now shows hours:minutes:seconds format for games longer than 1 hour
- Vector-based app icon for all screen densities (reduces APK size)

### Fixed
- **Critical**: Fixed MainActivity compilation errors (missing closing brace, type mismatches)
- **Critical**: Fixed opening book coordinate system (was using incorrect positions for first moves)
- Move destination indicators now show even when target square is occupied
- Icon compilation errors by migrating from corrupted PNG to vector drawables
- Opening moves now follow proper Chinese chess strategy

### Changed
- **App Icon**: Redesigned with classical Chinese aesthetic
  - Changed from bright red/gold to elegant slate gray/bronze/ivory palette
  - Changed character from "将" to "象" for better recognition
  - Inspired by traditional ink wash paintings and aged chess pieces
  - More refined and timeless appearance
- **UI Improvements**: Enhanced move highlighting system
  - Blue dashed circles for normal moves
  - Red dashed circles for capture moves
  - Brighter green border with glow effect for selected pieces
  - Small dots at center of destination squares for better visibility
- Opening book now uses proper board coordinates (Row 0-2 is BLACK, Row 7-9 is RED)

### Technical
- Removed corrupted PNG icon files (mipmap-*/ic_launcher.png)
- Added vector-based icons for API 24+ and API 26+ (adaptive icons)
- Improved code structure by properly closing setupGameController() function

## [1.0.0] - 2025-11-15

### Initial Release
- Professional-level Chinese Chess game for Android
- Advanced AI with Alpha-Beta pruning, iterative deepening, and transposition tables
- 5 difficulty levels (Beginner to Master)
- Three game modes: Player vs AI, Player vs Player, AI vs AI
- Custom board rendering with traditional Chinese chess aesthetics
- Sound effects for moves, captures, and check
- Move history display with Chinese notation
- Undo functionality
- Game statistics tracking (time, move count, material advantage)

[2.3.2]: https://github.com/yingwang/chinese_chess_mobile/compare/v2.3.1...v2.3.2
[2.3.1]: https://github.com/yingwang/chinese_chess_mobile/compare/v2.3.0...v2.3.1
[2.3.0]: https://github.com/yingwang/chinese_chess_mobile/compare/v2.2.1...v2.3.0
[1.1.0]: https://github.com/yingwang/chinese_chess_mobile/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/yingwang/chinese_chess_mobile/releases/tag/v1.0.0
