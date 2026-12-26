# Samsung Galaxy Tab 10.1 jako drugi monitor

[English version](README.md)

![Schemat komputera z Linuksem i tabletu z Androidem. Pokazuje obraz, dotyk i dźwięk po Wi-Fi oraz osobną próbę USB.](docs/architecture.png)

Projekt zamienia Samsunga GT-P7500 (Tegra 2, Android 4.0.4) w drugi monitor komputera z Linuksem i X11. Można przeciągać na niego okna, klikać i przeciągać jednym palcem oraz przewijać dwoma. Tablet może uruchomić odbiornik wraz z Androidem i czekać na komputer. Przeglądarka na tablecie nie jest potrzebna.

## Wdrożenie na Linuksie

Potrzebne są sesja X11 z RandR, ADB, Python 3 z PyGObject, GStreamer (przechwytywanie X11, JPEG i serwer RTSP), python-xlib oraz XTEST. Dźwięk wymaga PulseAudio i `parec`. Do budowy APK użyj JDK 17, Android SDK Platform 35 i Build Tools 35.0.0. APK ma docelowe API 15 i podpis obsługiwany przez Androida 4.0. Ścieżki narzędzi można podać przez `ANDROID_SDK_ROOT` i `JAVA_BUILD_BIN`.

1. Włącz debugowanie USB i podłącz jeden GT-P7500.
2. Ustaw `TABLET_MONITOR_IP` na adres **komputera** osiągalny z tabletu. Adres poniżej jest przykładowy.
3. Uruchom skrypt parowania. Zbuduje i zainstaluje APK, wygeneruje lokalny klucz, zapisze adres na tablecie i włączy autostart.
4. Przygotuj dodatkowe wyjście zgodnie z opisem układu monitorów. Nadajnik uruchamiaj ręcznie, kiedy go potrzebujesz.

```bash
export TABLET_MONITOR_IP=192.0.2.10
./pair-tablet.sh
./start-tablet-monitor.sh          # obraz i dotyk
./start-tablet-monitor.sh --audio  # wariant z dźwiękiem
```

W trybie audio przypisz wybranej aplikacji wyjście **Tablet Monitor** w mikserze PulseAudio. Jeśli przeglądarka działała już przed wystartowaniem PulseAudio, odświeżenie karty może przywrócić dźwięk. Ctrl+C zatrzymuje nadajnik, usuwa tymczasowe wyjście audio i przywraca jeden monitor. Tablet wraca do oczekiwania. Bufory obrazu i dźwięku są niezależne, synchronizacji nie kalibrowano.

```bash
TABLET_MONITOR_SIZE=640x360 TABLET_MONITOR_QUALITY=60 ./start-tablet-monitor.sh
```

Domyślny profil 960×540 daje czytelniejszy tekst. Profil 640×360 przyspiesza reakcję kosztem szczegółów. Autostart można wyłączyć przez `adb -d shell pm disable pl.agentmonitor.live/.MonitorBootReceiver` i przywrócić przez `pm enable`. Sprawdzono ponowne łączenie po wyłączeniu nadajnika. Po włączeniu autostartu nie testowano pełnego restartu Androida. Ekran blokady może wymagać odblokowania.

## Układ monitorów

Skrypt jest dopasowany do sprawdzonego układu X11. Monitor główny to `DP-3-3` (2560×1440), tablet znajduje się po lewej jako `HDMI-1`, a matryca laptopa jest wyłączona. Na innym komputerze dostosuj nazwy wyjść i geometrię. Sprawdź najpierw `xrandr --listmonitors` i `/sys/class/drm/card*-*/status`.

Logiczny monitor RandR przekazywał obraz, ale Yakuake zachowywał się jak przy jednym obszarze roboczym. Wymuszenie wykrywania portu HDMI dało aplikacjom osobne wyjście i rozwiązało zaobserwowany problem. Sterownik przyjął 1024×768, a bezpośredni tryb 1280×720 odrzucił. Skrypt ustawia `--scale-from 1280x720` i przechwytuje cały logiczny obszar 16:9. Nie potrzebowaliśmy sprzętowego adaptera HDMI dummy. Taki adapter jest alternatywą, jeśli sterownik nie pozwala wymusić aktywności pustego portu.

Na testowym komputerze wpisaliśmy `on` do pliku `status` właściwego złącza HDMI z uprawnieniami administratora. Aby cofnąć wymuszenie, wpisz `detect` do tego samego pliku. Zastąp ścieżkę przykładową swoim złączem. Skrypt wyłącza wyjście HDMI po zakończeniu, zachowując wymuszenie wykrywania na następny start.

```bash
# Przykład. Podstaw nazwę swojego złącza.
echo on | sudo tee /sys/class/drm/cardX-HDMI-A-Y/status
# Cofnięcie wymuszenia wykrywania:
echo detect | sudo tee /sys/class/drm/cardX-HDMI-A-Y/status
```

Jeśli po ponownym podłączeniu stacji dokującej lub monitora wróci mały ekran HDMI, pulpit mógł ponownie aktywować wymuszone złącze. Sprawdź `xrandr --listactivemonitors` i wyłącz tylko wyjście tabletu poleceniem `xrandr --output HDMI-1 --off`. Aby usunąć wymuszenie, użyj `detect` jak wyżej. Na testowym komputerze ponowne podłączenie stacji zmieniło również nazwę RandR monitora zewnętrznego. Sprawdź aktualne nazwy przed uruchomieniem skryptu. Jeśli film w Firefoksie jest cichy, a dźwięk testowy działa, sprawdź `pactl list short sink-inputs` podczas odtwarzania. W naszej sesji odświeżenie karty przywróciło strumień Firefoksa w PulseAudio.

## Jak płynie obraz, dotyk i dźwięk

| Tryb | Transport | Wynik |
| --- | --- | --- |
| Wi‑Fi, pulpit interaktywny | GStreamer przechwytuje lewy obszar X11. TCP 8560 przenosi klatki JPEG z nagłówkiem długości. Nadajnik czeka na potwierdzenie rysowania, a kolejka trzyma najnowszą klatkę. | 640×360: ok. 8–10 kl./s i 130–155 ms do potwierdzenia. 960×540: ok. 5–6 kl./s i ok. 200 ms. Pomiar zawiera drogę zwrotną i nie mierzy czasu reakcji fizycznego LCD. |
| Wi‑Fi, dotyk i dźwięk | Tablet odsyła dotyk tym samym połączeniem. XTEST zamienia gesty na zdarzenia myszy. PCM stereo 44,1 kHz idzie osobnym TCP na 8561, a Android odtwarza go przez AudioTrack. | Potwierdzono kliknięcia i przewijanie dwoma palcami w obu kierunkach. Dźwięk potwierdzono dzwonkiem systemowym i odtwarzaniem w przeglądarce. |
| Wi‑Fi, próba RTSP | GStreamer wysyła H.264/RTP. Bezpośredni RTSP używał UDP dla obrazu. Osobno sprawdzono tunel z mediami RTSP przez TCP po Wi‑Fi. | Sprzętowy dekoder NVIDIA obsłużył obraz testowy 1280×800 przy ok. 30 kl./s. Bufor MediaPlayer oznaczał kilka sekund opóźnienia. |
| USB, próba RTSP | ADB przekierowuje TCP 27184 do tabletu. Aplikacja przekazuje RTSP między MediaPlayer a komputerem. Odtwarzacz po próbie UDP przechodzi na RTSP z mediami przez TCP. | Obraz testowy 1280×800 przy ok. 30 kl./s, dekoder `OMX.Nvidia.h264.decode`. To osobny test względem interaktywnego trybu JPEG. |

Tryb Wi‑Fi używa lokalnego tokenu i transportu bez szyfrowania. Używaj zaufanej sieci lokalnej. Nadajnik USB nasłuchuje na adresie lokalnym.

```bash
adb -d forward tcp:27184 tcp:27184
/usr/bin/python3 live_rtsp.py --width 1280 --height 800 --fps 30 --seconds 65
# W drugim terminalu podczas pracy nadajnika:
adb -d shell am start -n pl.agentmonitor.live/.LiveActivity --ez rtsp true --ei seconds 70
# Po zakończeniu:
adb -d forward --remove tcp:27184
```

## Wyniki prac nad tabletem

Zapis do fb0 i pojedynczy pan pozwoliły pokazać panel testowy. Po zakończeniu program przywracał wcześniejszą zawartość bufora, czyli logo Samsunga. Uptime rósł, a procesy nie zmieniły PID. To wykluczyło restart w tym teście. Kontroler Tegra zmieniał adres odczytu obrazu mimo niezmiennego offsetu pan. Stąd przejście na aplikację z Android Surface.

W trybie RTSP Android rezerwował 48 pikseli na pasek systemowy. W trybie JPEG użytkownik zgłosił, że pasek przestał być widoczny. Pulpit 16:9 zachowuje proporcje na matrycy 16:10 dzięki marginesom. RTSP okazał się płynny do oglądania, a JPEG lepszy do interakcji. Odbiornik H.264 z krótką kolejką pozostaje pomysłem. Port Linuksa dla pokrewnego wariantu Wi‑Fi nie potwierdził zgodności z GT-P7500, więc zachowaliśmy Androida.

Normalny odbiornik utrzymuje ekran włączony przez flagę okna. Osobny skrypt buduje opcjonalne narzędzie do wydłużenia systemowego timeoutu. W repozytorium są też źródła diagnostyki fb0. Skrypt `test-panel.sh` wymaga samodzielnie zbudowanego pliku ARM (`zig cc -target arm-linux-musleabi -mcpu=cortex_a9-neon -Os -static panel.c -o panel`). Na testowym tablecie wyłączyliśmy także autostart niewykorzystywanych aplikacji. Skrypt parowania nie zmienia ich ustawień.

## Pomysł na Windows

Można zachować odbiornik Android i protokół z trybu Wi‑Fi. Nadajnik Windows potrzebowałby osobnego wyjścia, np. adaptera HDMI dummy lub sterownika wirtualnego monitora [IddCx](https://learn.microsoft.com/en-us/windows-hardware/drivers/display/indirect-display-driver-model-overview). Obraz można przechwytywać przez [DXGI Desktop Duplication](https://learn.microsoft.com/en-us/windows/win32/direct3ddxgi/desktop-dup-api). Kanał dotyku i dźwięku wymagałby odpowiedników XTEST i PulseAudio po stronie Windows. Tego wariantu jeszcze nie wdrożono ani nie testowano.
