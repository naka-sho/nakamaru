# nakamaru

秀丸エディタの操作感を参考にした、Java Swing製の独立したテキストエディタです。Java 25以上と日本語フォントのあるデスクトップ環境で利用できます。ネット接続や追加ライブラリは不要です。

## 起動

このフォルダで次を実行します。ファイル名は省略でき、複数指定もできます。

    java -jar nakamaru.jar
    java -jar nakamaru.jar "メモ.txt" "日記.txt"

## 操作

| キー | 操作 |
| --- | --- |
| Ctrl+N / O / S | 新規作成 / 開く / 上書き保存 |
| Ctrl+Shift+S | 名前を付けて保存、文字コード・改行コードの変更 |
| Ctrl+W | タブを閉じる |
| Ctrl+PageUp / PageDown | 前 / 次のタブ |
| Ctrl+Z / Y | 元に戻す / やり直し |
| Ctrl+F / F3 / Shift+F3 | 検索 / 下候補 / 上候補 |
| Ctrl+H | 置換。選択範囲が一致すると「置換して次へ」で1件置換。一致しない場合は次を検索 |
| Ctrl+G | 指定行へ移動 |
| Ctrl+= / Ctrl+- / Ctrl+0 | 拡大 / 縮小 / 標準サイズ |

正規表現はJavaの構文です。置換では $1 で最初のキャプチャを参照できます。「すべて置換」は現在のタブ全体が対象です。

## ファイルの扱い

新規ファイルはUTF-8、OS標準の改行です。BOM付きUTF-8・UTF-16LE/BEを識別し、BOMなしはUTF-8、次にWindows-31Jの順で読み込みます。文字化けしたら保存せず閉じ、「開く」でEUC-JPなどを明示してください。混在する改行は保存時に統一されます。外部での同時編集は検出しません。ファイル全体をメモリに読み込むため、巨大なログには不向きです。

## ビルドとテスト

JDK 25以上でLinux/macOSは ./build.sh、Windowsは build.bat を実行します。テストはGUI環境で実行します。Windowsでは下記のクラスパス区切りをセミコロンに変更してください。

    javac --release 25 -encoding UTF-8 -cp nakamaru.jar -d build test/Smoke.java
    java -ea -cp nakamaru.jar:build Smoke
