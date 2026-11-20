# ローカルAI（試作）

Pixel 10 Pro 以上の Android スマホで、AI モデルを端末に保存して **通信なし** で会話するアプリの試作です（オンライン検索を選んだときだけ、検索する言葉を外に送ります）。

- 推論: Google 公式の [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM)（`litertlm-android` 0.19.1）
- 標準モデル: Gemma 4 E4B（約 3.7GB）。E2B・Gemma 3 1B・Qwen 2.5 1.5B も選べる
- モデル入替: おすすめ一覧からダウンロード / URL（.litertlm）から追加 / 端末内ファイルの取り込み
- GPU で読み込めないときは自動で CPU に切り替え
- 会話は端末内（`filesDir/chats`）に保存。履歴を開くと続きから話せる
- 思考モード（Gemma 4）、温度、扱える長さ、基本の指示を設定で変更
- 会話からの学習（記憶タブ）: 会話を切り替えたときや「覚える」で、AI が会話を読み返して
  プロフィール・話し方の好み・会話の要約を書き出す。候補は承認してから使う（自動承認も可）。
  次の会話では承認済みの記憶と、最初の質問に近い過去の要約（最大3件）を指示文に添える。
  応答の 👍👎 も好みを学ぶ手がかりにする。記憶は JSON で書き出し・読み込みできる
- 音声会話: 🎙 で日本語で話しかけ、返答を文ごとに読み上げる（Android の音声認識・TextToSpeech。
  端末内の日本語認識があればオフライン）。ハンズフリーなら話し終わると自動でまた聞き取る。
  画面を開いた時点で認識の部品を用意し、話せる状態になると短い音で知らせる。設定で Google の高精度認識（通信あり）に切替可
- Google カレンダー: 端末に同期されたカレンダーを LiteRT-LM の道具呼び出しで確認・登録（Gemma 4）。
  登録は確認カードの「登録」（音声なら「はい」）で確定する。Google の API や OAuth は使わない
- オンライン検索（Gemma 4 の道具呼び出し `search_web` / `read_web_page`）:
  - DuckDuckGo（APIキー不要）: `html.duckduckgo.com/html/` の結果ページを jsoup で読む。公式 API ではないので、
    ページの作りが変わったり機械的アクセスと判断されたりすると使えなくなる。Brave のキーがあれば失敗時に Brave で探し直す
  - Brave Search API: 公式 API（`X-Subscription-Token`）。キーは設定で入力し端末内にだけ保存
  - 検索のたびに上位のページ本文も先に読んで渡し、リンクだけでなく具体的な答えを書かせる
  - 天気は `get_weather`（Open-Meteo、APIキー不要）で予報の数値を取る。地名を言わないときは設定の「天気の地域」
  - 生活情報（APIキー不要）: `get_news`（NHK・Google ニュースの RSS）、`get_disaster_info`（気象庁の警報・注意報＋P2P地震情報）、
    `get_holidays`（holidays-jp）、`get_exchange_rate`（Frankfurter / 欧州中央銀行）、`search_wikipedia`
  - 回答の URL はタップでブラウザが開く。外に出るのは検索語・地名と読むページの URL だけ
- 写真検索（`search_photos`）: EmbeddingGemma 2（740M、約 485MB、MediaPipe `tasks-retrieval` の UniversalEmbedder）で
  写真のサムネイル（512px）と言葉を同じベクトル空間に置き、言葉＋撮影日の範囲で探す。索引は `filesDir/photo_index.bin`。
  新しい写真から順に登録し、途中で止めても再開できる。起動時と検索時に削除済みの写真を索引から外し、起動時は新しい写真も自動で登録する。見つけた写真はチャットに並べ、押すと写真アプリで開く

仕様書（実現性と構成、今後の段階）: https://claude.ai/artifact/Jn7r3Bg8N6j2zFWbpyBeDG

## インストール

[Release `local-ai-latest`](https://github.com/okame-jiiya/code002/releases/tag/local-ai-latest) の `LocalAi-debug.apk` をスマホで開いてインストールします（リポジトリが非公開のため GitHub へのログインが必要）。

## 構成

| 場所 | 役割 |
| --- | --- |
| `domain/` | モデル一覧、URL の解釈、履歴の切り詰め、記憶の抽出・統合・検索（Android に依存しない。単体テストあり） |
| `data/` | 設定・会話・記憶の保存、モデルのダウンロード（DownloadManager）と取り込み、カレンダー（`CalendarRepo`）、音声（`VoiceIO`）、検索（`WebSearchClient`）、写真の索引（`PhotoIndexer`） |
| `llm/` | LiteRT-LM の読み込み・会話・停止（`LlmEngine`）、道具（`CalendarTools`、`SearchTools`、`PhotoTools`） |
| `ui/` | Compose の画面（チャット / モデル / 設定） |

## 次の段階

1. Gmail（Google Cloud の OAuth クライアントが必要）
2. 専門知識パック（法律・会計税務から。EmbeddingGemma 2 で検索して出典つきで回答。記憶の検索も同じ仕組みに置き換える）
3. 画像・音楽生成、低解像度の GIF アニメ
