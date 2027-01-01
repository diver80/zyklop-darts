"""Writes index.html, de/index.html and sitemap.xml from one template. Run: python3 docs/build.py"""
import json, pathlib
HERE = pathlib.Path(__file__).parent; BASE = 'https://diver80.github.io/zyklop-darts/'; REPO = 'https://github.com/diver80/zyklop-darts'
T = {
'en': dict(url=BASE, root='', loc='en_US', alt='de_DE', other='de/', otherlang='de', othername='Deutsch',
  title='Zyklop Darts: Automatic Dart Scoring with One Android Phone', desc='Free, open-source Android app that scores steel darts with a single phone camera. Live scoreboard on any screen, no account, no cloud.',
  h='One camera. Every dart.', sub='Put your Android phone next to the board and play. Zyklop Darts sees each steel dart, keeps score and shows the match on any screen in the room.',
  get='Download for Android', src='View on GitHub', early='Early version for testing. Android 10 or newer, 64-bit ARM.', vid='Watch it count', vidsub='42 seconds, recorded in the app on an Android emulator with demo photos.', vlabel='Video tour of Zyklop Darts',
  f=[('Finds the board','The app locates every wire by itself. The calibration view shows how well it fits, and you can set it by hand.'),
     ('Shows the match anywhere','Open one address in a browser on Linux, Windows or macOS. Scores, hits, camera picture and the caller all come along.'),
     ('Lets you correct it','Tap a dart to change it. Hits the app is unsure about carry a question mark. In the browser you can also click a dart and type the number.'),
     ('Calls what you want','Tick what you want to hear, such as every dart, the total or the next player. The sound plays on the computer, the phone or both.'),
     ('Stays at home','Pictures are processed on the phone. No account, no cloud, no ads.'),
     ('Runs from the browser','Undo, next player, new game and all settings are on the scoreboard page.')],
  how='How to set it up', steps=['Mount the phone firmly, slightly to the side, 1 to 1.5 m from the board.','Open the calibration and check that the lines lie on the wires.','Enter up to 8 players, pick 301, 501 or 701, and throw.','For the big monitor, open zyklop.local:8080 in a browser on the same Wi-Fi and tap “Allow” on the phone (from version 0.5). Or enter the full address shown in the app.'],
  own='Our setup', ownsub='This is what we use for testing at a real board.', rig=[('Phone','Google Pixel 7a. It stays plugged in while we play.'),('Mount','A phone tripod, for example <a href="https://www.amazon.de/dp/B0C6KDQQMD" rel="nofollow noopener">this one on Amazon.de</a>. This is not an affiliate link.'),('Scoreboard','A browser on a computer in the same Wi-Fi, which also plays the sound.')],
  tips='Light the board evenly and keep the phone out of the way of the darts. Let air reach it: when it gets hot, Android slows it down and the score appears later.',
  faq='Good to know', q=[('How accurate is it?','We tested with photos of 408 throws that we did not use for training. Version 0.2.0 scored 91 percent of them correctly, and version 0.3.0 reaches 98 percent. We also used these photos to choose detection rules, and they all show similar boards, so expect more corrections with your board and darts. On a Pixel 7a at a real board we have played only a few rounds so far.'),
     ('Do I need several cameras?','No. One phone camera is enough. In return, a dart can hide the tip of another one, and then you may have to correct it.'),
     ('Does it work with soft-tip darts?','It is made for steel darts on a bristle board.'),('Is there an iPhone version?','Not yet. The scoreboard runs in any browser, but the camera app is for Android.'),
     ('What does it cost?','Nothing. Zyklop Darts is free software under AGPL-3.0, and the whole source code is on GitHub.')],
  foot='Demo photos and training data: dartscribe by Ercan Akyürek, CC BY-SA 4.0.', shot1='Game screen with score, board and three darts', shot2='Calibration screen with all wires drawn over the camera picture', shot3='Scoreboard in a browser', shot4='Correcting a dart in the browser', shot5='Settings in the browser: choose what is called'),
'de': dict(url=BASE+'de/', root='../', loc='de_DE', alt='en_US', other='../', otherlang='en', othername='English',
  title='Zyklop Darts: Automatisch Darts zählen mit einem Android-Handy', desc='Kostenlose Open-Source-App für Android, die Steeldarts mit nur einer Handykamera zählt. Live-Anzeige auf jedem Monitor, ohne Konto und ohne Cloud.',
  h='Eine Kamera. Jeder Dart.', sub='Stell dein Android-Handy neben die Scheibe und spiel los. Zyklop Darts erkennt jeden Steeldart, zählt mit und zeigt das Match auf jedem Bildschirm im Raum.',
  get='Für Android laden', src='Auf GitHub ansehen', early='Frühe Version zum Testen. Android 10 oder neuer, 64-Bit-ARM.', vid='So zählt die App', vidsub='42 Sekunden, aufgenommen in der App im Android-Emulator mit Demofotos.', vlabel='Videotour durch Zyklop Darts',
  f=[('Findet die Scheibe','Die App erkennt alle Drähte selbst. Die Kalibrierung zeigt, wie gut es passt, und du kannst von Hand nachstellen.'),
     ('Zeigt das Match überall','Öffne eine Adresse im Browser unter Linux, Windows oder macOS. Punkte, Treffer, Kamerabild und Ansage sind dabei.'),
     ('Lässt sich korrigieren','Tipp auf einen Dart, um ihn zu ändern. Unsichere Treffer tragen ein Fragezeichen. Im Browser klickst du den Dart an und tippst die Zahl.'),
     ('Sagt an, was du willst','Hak an, was du hören willst, zum Beispiel jeden Treffer, die Summe oder den Spielerwechsel. Der Ton kommt aus dem Rechner, dem Handy oder beiden.'),
     ('Bleibt zu Hause','Die Bilder werden auf dem Handy ausgewertet. Kein Konto, keine Cloud, keine Werbung.'),
     ('Lässt sich im Browser steuern','Zurück, nächster Spieler, neues Spiel und alle Einstellungen findest du direkt auf der Anzeige.')],
  how='So richtest du es ein', steps=['Stell das Handy fest auf, leicht seitlich, 1 bis 1,5 m vor der Scheibe.','Öffne die Kalibrierung und prüf, ob die Linien auf den Drähten liegen.','Trag bis zu 8 Spieler ein, wähl 301, 501 oder 701 und wirf.','Für den großen Monitor öffnest du zyklop.local:8080 in einem Browser im selben WLAN und tippst am Handy auf „Erlauben“ (ab Version 0.5). Oder du gibst die vollständige Adresse aus der App ein.'],
  own='Unser Aufbau', ownsub='Damit testen wir an einer echten Scheibe.', rig=[('Handy','Google Pixel 7a. Beim Spielen hängt es am Ladekabel.'),('Halterung','Ein Handystativ, zum Beispiel <a href="https://www.amazon.de/dp/B0C6KDQQMD" rel="nofollow noopener">dieses bei Amazon.de</a>. Das ist kein Werbelink.'),('Anzeige','Ein Browser auf einem Rechner im selben WLAN, der auch den Ton abspielt.')],
  tips='Beleuchte die Scheibe gleichmäßig und stell das Handy so, dass kein Dart es trifft. Lass Luft ans Handy: Wird es heiß, bremst Android es aus, und die Punkte kommen später.',
  faq='Gut zu wissen', q=[('Wie genau ist die Erkennung?','Getestet haben wir mit Fotos von 408 Würfen, die nicht in unser Training eingeflossen sind. Version 0.2.0 zählt davon 91 Prozent richtig, Version 0.3.0 schafft 98 Prozent. Mit denselben Fotos haben wir auch Erkennungsregeln ausgewählt, und sie zeigen alle ähnliche Scheiben. Mit deiner Scheibe und deinen Darts musst du deshalb wohl öfter korrigieren. Mit einem Pixel 7a an einer echten Scheibe haben wir bisher nur ein paar Runden gespielt.'),
     ('Brauche ich mehrere Kameras?','Nein, eine Handykamera reicht. Dafür kann ein Dart die Spitze eines anderen verdecken, dann musst du vielleicht korrigieren.'),
     ('Geht das auch mit Softdarts?','Die App ist für Steeldarts auf einer Borstenscheibe gemacht.'),('Gibt es eine iPhone-Version?','Noch nicht. Die Anzeige läuft in jedem Browser, die Kamera-App gibt es für Android.'),
     ('Was kostet die App?','Nichts. Zyklop Darts ist freie Software unter AGPL-3.0, der gesamte Quellcode liegt auf GitHub.')],
  foot='Demofotos und Trainingsdaten: dartscribe von Ercan Akyürek, CC BY-SA 4.0.', shot1='Spielansicht mit Punktestand, Scheibe und drei Darts', shot2='Kalibrierung mit allen Drähten über dem Kamerabild', shot3='Anzeige im Browser', shot4='Einen Dart im Browser korrigieren', shot5='Einstellungen im Browser: auswählen, was angesagt wird')}
CSS = ''':root{color-scheme:light dark;--bg:#fbfbfd;--card:#fff;--ink:#1d1d1f;--dim:#63636a;--go:#1f7a35;--line:#e3e3e8}
@media(prefers-color-scheme:dark){:root{--bg:#0b0b0d;--card:#1c1c1e;--ink:#f5f5f7;--dim:#a1a1a6;--go:#30d158;--line:#2c2c2e}}
*{box-sizing:border-box}html{scroll-behavior:smooth}body{margin:0;background:var(--bg);color:var(--ink);font:18px/1.55 -apple-system,BlinkMacSystemFont,"SF Pro Text",Inter,"Segoe UI",Roboto,sans-serif}
main,header,footer{max-width:1080px;margin:auto;padding:0 20px}header{display:flex;align-items:center;justify-content:space-between;height:68px}header a{display:flex;align-items:center;gap:10px;color:var(--ink);text-decoration:none;font-weight:600}header a+a{color:var(--dim);font-weight:400}
h1,h2,h3{letter-spacing:-.025em;line-height:1.08;text-wrap:balance;margin:0}h1{font-size:clamp(44px,8vw,88px)}h2{font-size:clamp(32px,5vw,48px)}h3{font-size:21px;line-height:1.25}p{margin:0;color:var(--dim)}
.hero{text-align:center;padding:64px 0 56px}.hero p.s{font-size:clamp(19px,2.4vw,23px);max-width:680px;margin:22px auto 30px}.b{display:inline-block;padding:13px 24px;border-radius:99px;text-decoration:none;font-weight:600;margin:5px}.b1{background:var(--go);color:#fff}@media(prefers-color-scheme:dark){.b1{color:#00210a}}.b2{color:var(--go)}.e{font-size:15px;margin-top:14px}
video{width:100%;height:auto;display:block;border-radius:20px;background:#0b0b0d;border:1px solid var(--line);aspect-ratio:16/9}section{padding:56px 0}.v p{margin:10px 0 24px}
.g{display:grid;grid-template-columns:repeat(2,1fr);gap:36px 56px}.g p{margin-top:8px}.sh{display:flex;gap:28px;justify-content:center;align-items:center}.sh img{border-radius:26px;border:1px solid var(--line);height:auto;max-width:100%}.sh .ph{width:22%}.sh .mo{width:50%;border-radius:14px}
ol{padding-left:1.3em;margin:24px 0 0;max-width:720px}li{padding:7px 0 7px 6px}li::marker{color:var(--go);font-weight:600}details{border-top:1px solid var(--line);padding:18px 0}details:last-child{border-bottom:1px solid var(--line)}summary{cursor:pointer;font-weight:600;font-size:19px}details p{margin-top:10px;max-width:720px}.q{margin-top:26px}
.o{max-width:720px;margin-top:12px}dl{margin:24px 0;max-width:720px}dl div{display:grid;grid-template-columns:140px 1fr;gap:16px;padding:12px 0;border-top:1px solid var(--line)}dt{font-weight:600}dd{margin:0;color:var(--dim)}
a{color:var(--go)}a:focus-visible,summary:focus-visible{outline:3px solid var(--go);outline-offset:3px;border-radius:6px}footer{border-top:1px solid var(--line);padding:26px 20px 50px;font-size:14px}footer p+p{margin-top:6px}
.two{display:grid;grid-template-columns:1fr 1fr;gap:28px;padding-top:0}figure{margin:0}.two img{width:100%;height:auto;border-radius:14px;border:1px solid var(--line)}figcaption{font-size:15px;color:var(--dim);margin-top:8px}
@media(max-width:720px){.two{grid-template-columns:1fr}dl div{grid-template-columns:1fr;gap:2px}.g{grid-template-columns:1fr}.sh{flex-wrap:wrap}.sh .ph{width:44%}.sh .mo{width:100%}.hero{padding-top:36px}}'''
def page(l, t):
    r = t['root']; alts = ''.join(f'\n  <link rel="alternate" hreflang="{h}" href="{u}">' for h, u in (('en', BASE), ('de', BASE+'de/'), ('x-default', BASE)))
    ld = [{'@context':'https://schema.org','@type':'SoftwareApplication','name':'Zyklop Darts','description':t['desc'],'url':t['url'],'image':BASE+'screenshots/social.png','applicationCategory':'SportsApplication','operatingSystem':'Android 10+','inLanguage':['en','de'],'offers':{'@type':'Offer','price':'0','priceCurrency':'EUR'},'license':'https://www.gnu.org/licenses/agpl-3.0.html','downloadUrl':REPO+'/releases','sameAs':REPO},
          {'@context':'https://schema.org','@type':'VideoObject','name':t['vlabel'],'description':t['desc'],'thumbnailUrl':BASE+f'video/poster-{l}.png','contentUrl':BASE+f'video/zyklop-darts-{l}.mp4','uploadDate':'2027-01-01T12:00:00+01:00','duration':'PT42S'}]
    return f'''<!doctype html>
<html lang="{l}">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>{t['title']}</title>
  <meta name="description" content="{t['desc']}">
  <meta name="google-site-verification" content="QXeXxkEsuB1VmNJ27wkwxd_Sc5hu9A9VaMc7qvH9FL8">
  <link rel="canonical" href="{t['url']}">{alts}
  <link rel="icon" type="image/svg+xml" href="{r}icon.svg">
  <meta property="og:type" content="website">
  <meta property="og:site_name" content="Zyklop Darts">
  <meta property="og:url" content="{t['url']}">
  <meta property="og:locale" content="{t['loc']}">
  <meta property="og:locale:alternate" content="{t['alt']}">
  <meta property="og:title" content="{t['title']}">
  <meta property="og:description" content="{t['desc']}">
  <meta property="og:image" content="{BASE}screenshots/social.png">
  <meta name="twitter:card" content="summary_large_image">
  <script type="application/ld+json">{json.dumps(ld, ensure_ascii=False)}</script>
  <style>{CSS}</style>
</head>
<body>
<header><a href="{t['url']}"><img src="{r}icon.svg" width="32" height="32" alt="">Zyklop Darts</a><a href="{t['other']}" hreflang="{t['otherlang']}" lang="{t['otherlang']}">{t['othername']}</a></header>
<main>
  <div class="hero"><h1>{t['h']}</h1><p class="s">{t['sub']}</p><a class="b b1" href="{REPO}/releases">{t['get']}</a><a class="b b2" href="{REPO}">{t['src']}</a><p class="e">{t['early']}</p></div>
  <section class="v" id="video"><h2>{t['vid']}</h2><p>{t['vidsub']}</p><video controls muted playsinline preload="metadata" width="1920" height="1080" poster="{r}video/poster-{l}.png" aria-label="{t['vlabel']}"><source src="{r}video/zyklop-darts-{l}.mp4" type="video/mp4"></video></section>
  <section class="g">{''.join(f'<div><h3>{a}</h3><p>{b}</p></div>' for a, b in t['f'])}</section>
  <section class="sh"><img class="ph" src="{r}screenshots/calibrate-{l}.png" width="540" height="1212" loading="lazy" alt="{t['shot2']}"><img class="ph" src="{r}screenshots/game-{l}.png" width="540" height="1212" loading="lazy" alt="{t['shot1']}"><img class="mo" src="{r}screenshots/monitor-{l}.png" width="1600" height="900" loading="lazy" alt="{t['shot3']}"></section>
  <section class="two">{''.join(f'<figure><img src="{r}screenshots/{n}-{l}.png" width="1600" height="900" loading="lazy" alt=""><figcaption>{c}</figcaption></figure>' for n, c in (('correct', t['shot4']), ('settings', t['shot5'])))}</section>
  <section><h2>{t['how']}</h2><ol>{''.join(f'<li>{s}</li>' for s in t['steps'])}</ol></section>
  <section id="setup"><h2>{t['own']}</h2><p class="o">{t['ownsub']}</p><dl>{''.join(f'<div><dt>{a}</dt><dd>{b}</dd></div>' for a, b in t['rig'])}</dl><p class="o">{t['tips']}</p></section>
  <section><h2>{t['faq']}</h2><div class="q">{''.join(f'<details><summary>{a}</summary><p>{b}</p></details>' for a, b in t['q'])}</div></section>
</main>
<footer><p>{t['foot']}</p><p><a href="{REPO}">GitHub</a> · <a href="{REPO}/blob/main/LICENSE">AGPL-3.0</a></p></footer>
</body>
</html>
'''
for l, t in T.items(): (HERE/('index.html' if l == 'en' else 'de/index.html')).write_text(page(l, t))
links = ''.join(f'\n    <xhtml:link rel="alternate" hreflang="{h}" href="{u}" />' for h, u in (('en', BASE), ('de', BASE+'de/'), ('x-default', BASE)))
(HERE/'sitemap.xml').write_text('<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9" xmlns:xhtml="http://www.w3.org/1999/xhtml">' + ''.join(f'\n  <url>\n    <loc>{u}</loc>\n    <lastmod>2027-01-01</lastmod>{links}\n  </url>' for u in (BASE, BASE+'de/')) + '\n</urlset>\n')
