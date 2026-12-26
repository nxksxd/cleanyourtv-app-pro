# F-Droid возможность сборки: доказательства (поток магазина S2, 23 октября 2026 г.)

Все, что указано ниже, выполнялось на хосте сборки в одноразовых контейнерах под общей блокировкой сборки из ветки `stores-s2` (основной 56802ac плюс коммиты этого потока). Образ F-Droid — это собственный образ CI и сервера сборки F-Droid, закрепленный дайджестом в `.github/workflows/fdroid.yml`:

| Вещь | Значение |
| :- | :- |
| F-Droid изображение | `registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie@sha256:1ea8bef1820bff06c2974e31b4fc4c79c364cd24231b86e71fa4b926797e0dac` (построено 21 октября 2026 г.), Debian 13.7 |
| JDK в нем | Debian `openjdk-21-jdk-headless` 21.0.12.1+1-1~deb13u1 |
| fdroidserver | git `2d1e622fbbce7eec379453983435e5b14bea22b5` (мастер, 22 октября 2026 г.) |
| Gradle | `gradlew-fdroid` из образа (обертки удалены, как на F-Droid): 8.9 для лаунчера, 9.7.1 для приложения |
| apksigcopier | Debian 1.1.1-1 (устанавливается на шаге `sudo` рецепта) |
| Эталонная сборка | `docker/repro` изображение (Темурин 21.0.12.1, закреплено), `scripts/repro-build.sh` в `/src` |

## 1. Связанные APK-файлы, восстановленные из исходного кода с зафиксированными подписями.

`scripts/fdroid-build-tv-apks.sh` с удаленными обоими APK, удаленными оболочками и удаленной строкой `signingConfig` исходной версии (что делает fdroidserver), оформить заказ на `/home/vagrant/build/tv.cleanyour.app`, Debian JDK 21:

```
==> launcher: assembleRelease in a copy of third_party/cleanyourtv/launcher (unsigned)
Found 8.9 via distributionUrl
BUILD SUCCESSFUL in 1m 10s
==> android/platform/src/main/assets/bundled/cleanyourtv-launcher.apk: size 421299, sha256 42692e10a44562f47ed63275578589ee61dae2356ff97f584ab8a59d56dc6bdd
    matches PinnedLauncher
==> curtain: :tv:curtain:assembleRelease (unsigned)
Found 9.7.1 via distributionUrl
BUILD SUCCESSFUL in 1m 41s
==> android/platform/src/main/assets/bundled/cleanyourtv-curtain.apk: size 65955, sha256 eb21e112c97121a3ed7f4db1c7fbf2169bc172a14bb3f8ca781079de4651662e
    matches PinnedCurtain
==> both bundled APKs rebuilt from source and match their pins
```

Затем сборка приложения в том же контейнере запускалась `:core:trust:verifyCurtainPin` и `:core:trust:verifyLauncherPin` без изменений («входящая в комплект программа запуска соответствует его PIN-коду: 42692e10..., подписчик 57641815...»). Блоки подписи (`android/platform/signatures/<asset>/APKSigningBlock` и `APKSigningBlockOffset`) были созданы с помощью `apksigcopier extract` из зафиксированных подписанных APK; новый помощник `forge_extract_signature` (используемый `build-launcher-on-forge.sh` и `build-curtain-on-forge.sh` после подписания) создавал файлы, идентичные по байтам, из встроенной программы запуска.

## 2. JDK: повторная фиксация не требуется.

Прикрепленный лаунчер собран на Темурине 17 (LAUNCHER-250-build-output.txt). Неподписанная программа запуска, построенная на базе JDK 21 Debian плюс зафиксированный блок подписи, представляет собой закрепленный APK байт за байтом (раздел 1), поэтому 17 и 21 дают одну и ту же программу запуска 2.5, а PinnedLauncher остается. Занавес уже был построен на JDK 21 и тоже соответствует. `build-launcher-on-forge.sh` теперь основан на `eclipse-temurin:21-jdk`, поэтому будущие кнопки запуска будут исходить из основных вариантов использования JDK F-Droid; он не был перезапущен (переподписка является ключевой операцией и ничего не изменилось).

## 3. Детерминизм приложений в среде F-Droid

| Беги | Изображение, JDK | Путь оформления заказа | Процессоры (JVM) | Gradle | Пакеты APK | Без знака `app-release` SHA-256 |
| :- | :- | :- | :- | :- | :- | :- |
| Ссылка | докер/репро, Темурин 21 | `/src` | 4 | обертка, `--no-build-cache` | совершенный | `9d10f5bebcfedbbd940d33c44aece4d6f23783a2e355edd16a612355c0b64cf4` |
| F-Droid-подобный | сервер сборки, Debian 21 | `/home/vagrant/build/tv.cleanyour.app` | 8 | gradlew-fdroid в `app/` | перестроен (раздел 1) | `9d10f5bebcfedbbd940d33c44aece4d6f23783a2e355edd16a612355c0b64cf4` |
| `fdroid build` | сервер сборки, Debian 21 | `/home/vagrant/work/data/build/tv.cleanyour.app` | 2 | fdroidserver, пустой дом Gradle | восстановлен по рецепту | по сравнению с опубликованной версией 0.2.0 APK: совпадение |
| `scripts/fdroid-check.sh` | сервер сборки (по дайджесту), Debian 21 | `/home/vagrant/fdroiddata/build/tv.cleanyour.app` | 4 | fdroidserver, пустой Gradle домашний и SDK | восстановлен по рецепту | `9d10f5bebcfedbbd940d33c44aece4d6f23783a2e355edd16a612355c0b64cf4`, сравнить: совпадение |

Никакого дрейфа: одни и те же байты для JDK поставщика, пути, количества процессоров (2, 4 и 8), Gradle средства запуска и холодного или теплого Gradle дома. `assets/dexopt/baseline.prof` (profileinstaller, из профилей библиотек; приложение не имеет собственного `baseline-prof.txt`) является частью этих идентичных байтов, поэтому не требует обходного пути (в отличие от цикла перестройки, который некоторые приложения содержат в fdroiddata). В приложении не было изменений, связанных с APK, начиная с версии 0.2.0, поэтому опубликованная версия 0.2.0 APK является подходящей ссылкой; прогон `fdroid build` напечатал:

```
INFO: Successfully built tv.cleanyour.app:2 from 7e9f5fecec8c9f8c5b269159adb4815d9436af9b
INFO: ...retrieving https://github.com/udhaykumarbala/cleanyourtv-app/releases/download/v0.2.0/cleanyourtv-0.2.0.apk
INFO: compared built binary to supplied reference binary successfully
INFO: supplied reference binary has allowed signer eaf7af3867bb29ff4bb038854842c93f42ffe4198a087e611cb18f925201cd65
INFO: 1 build succeeded
```

и та же проверка через `scripts/fdroid-check.sh` (что выполняет задание CI):

```
==> tv.cleanyour.app 0.2.0 (2) at 6966dbaab80a85060cee7f55d110e8a512094d63, gradle flavour: yes
9d10f5bebcfedbbd940d33c44aece4d6f23783a2e355edd16a612355c0b64cf4  tv.cleanyour.app_2-unsigned.apk
signer eaf7af3867bb29ff4bb038854842c93f42ffe4198a087e611cb18f925201cd65 is in AllowedAPKSigningKeys
match: the signed APK is the F-Droid build plus our signature; F-Droid will publish it
```

Распознаватель Toolchain: плагин настроек foojay удален из `settings.gradle.kts` (и две его записи из `gradle/verification-metadata.xml`). `jvmToolchain(21)` модулей JVM удовлетворяется JDK, который запускает Gradle; каждый прогон выше построен без него, поэтому рецепт не требует предварительной сборки.

Сканер: сканер fdroidserver удаляет jar-файлы-обертки и два APK-файла и не находит ничего, кроме двух файлов `APKSigningBlock` (двоичных, без расширения), которые в рецепте указаны в `scanignore`. fdroidserver также удаляет строки `signingConfig` из исходной программы запуска и проекта крепления модуля-карты `build.gradle` (записывается как «Очищенный build.gradle конфигураций подписи ключей»); ни один из них не меняет выходные данные.

## 4. Лицензия на обои для темы

Пакеты приложений из исходной версии `themes/` (ядро/спецификация `bundleThemes`): `default/config.json`, `aurora/config.json`, `aurora/wallpaper.jpg` и `six-columns/config.json`. Единственное изображение — `themes/aurora/wallpaper.jpg` (1920x1080 JPEG, 92 891 байт, мягкий бирюзово-фиолетовый градиент на темно-синем с зернистостью), добавленное автором исходной версии (Gathin23) в коммите исходной версии b01bb94 (19 октября 2026 г., «themes/: default, aurora and Six-columns»). Восходящий репозиторий — MIT («Авторские права (c) 2026 Gathin»); нигде в исходной версии изображения нет отдельной лицензии, авторства или источника (README, themes/README.md, сообщение о фиксации), а JPEG не содержит EXIF ​​или метаданных создателя. `themes/dussehra/wallpaper.jpg` не входит в комплект.

Вывод: картинка является собственным вкладом автора в репозиторий MIT, поэтому скорее всего она MIT такая же, как и остальные, но это нигде не указано. На бумаге это не совсем бесплатно. Предлагаемое исправление без внесения изменений в исходную версию самостоятельно: попросите Gathin подтвердить в письменной форме (ответ на проблему в исходной ветке или строку в `themes/README.md`, например «Обои в этой папке являются оригинальными произведениями и MIT лицензированы, как и остальная часть репозитория») и свяжите ее в F-Droid мерж-реквесте (`docs/fdroid/MERGE-REQUEST.md` имеет место). Если он не может подтвердить, уберите `aurora/wallpaper.jpg` из `bundleThemes` (тема полярного сияния тогда покажет цвет фона) или замените его градиентом, который мы создадим в сборке. В УВЕДОМЛЕНИЯХ ТРЕТЬИХ ЛИЦ теперь связанные темы именуются в исходной записи MIT.

## 5. Проверка метаданных

На `docs/fdroid/tv.cleanyour.app.yml` с текущим `config/categories.yml` fdroiddata: `fdroid readmeta` ок, `fdroid lint tv.cleanyour.app` выходит 0 без результатов, а зафиксированный файл является собственным выводом `fdroid rewritemeta` (он оборачивает длинные `Binaries` URL и упорядочивает `prebuild` перед `scanignore`). `.github/workflows/fdroid.yml`: очистка actionlint; очистка оболочки на `scripts/fdroid-build-tv-apks.sh` и `scripts/fdroid-check.sh`.

## 6. Объединенное дерево для 0.3.0 (вкусы магазина, `gradle: [full]`)

После объединения версий хранилища (S1) и этого потока рецепт создает версию `full` (`assembleFullRelease`, выходные данные `app/build/outputs/apk/full/release/app-full-release-unsigned.apk`), а `scripts/fdroid-check.sh` проверяет, что собранная сборка APK fdroid является этим файлом. Запустите фиксацию 98b3d1270de29eb1c2301eb648c1aa7fbeabc98e (имя версии 0.3.0, код версии 3) в том же закрепленном изображении и фиксацию fdroidserver, как указано выше:

```
==> tv.cleanyour.app 0.3.0 (3) at 98b3d1270de29eb1c2301eb648c1aa7fbeabc98e, gradle flavour full (assembleFullRelease)
==> both bundled APKs rebuilt from source and match their pins
INFO: Successfully built tv.cleanyour.app:3 from 98b3d1270de29eb1c2301eb648c1aa7fbeabc98e
==> the F-Droid build is app/build/outputs/apk/full/release/app-full-release-unsigned.apk
84a9f044a4d2b9a253f8ae6af3e03165121105e7536e64570cbac421174a2ac4  tv.cleanyour.app_3-unsigned.apk
```

`scripts/release-on-forge.sh --test-key` в одном коммите (docker/repro, две чистые сборки): беззнаковые полные APK `84a9f044a4d2b9a253f8ae6af3e03165121105e7536e64570cbac421174a2ac4` в обеих, те же байты, что и в сборке F-Droid; подписан одноразовым ключом, `apksigcopier compare: match` и «22 из 22 проверок пройдены (полные)»; игра AAB `dc4f2c1284fa7a1623bebd3a4c69cd0c7fc8382d459cbea5d5df9a856f32235d` в обоих случаях: «Пройдено 25 из 25 проверок (игра, связка)». Полная проверка этого коммита (eclipse-temurin JDK 21) дала тот же полный APK.

Метаданные этого коммита: `fdroid readmeta` ок, `fdroid lint tv.cleanyour.app` выход 0, а собственное определение версии checkupdates (`common.manifest_paths` и `parse_androidmanifests` на `app/build.gradle.kts`, полная версия) считывает имя версии 0.3.0 и код версии 3, как в рецепте. `fdroid rewritemeta` изменяет только комментарий-заполнитель выше `commit: v0.3.0`, который отправляется при отправке с полным хэшем фиксации.
