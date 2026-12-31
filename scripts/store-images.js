// Draws the icon, the banner and the screenshots for the stores, and the picture in the README, from the app's own icon and test screenshots.
// Run the tests first. Needs Playwright: node scripts/store-images.js
const { chromium } = require('playwright'), fs = require('fs'), path = require('path')
const root = path.join(__dirname, '..'), at = p => path.join(root, p), data = (p, type) => `data:${type};base64,${fs.readFileSync(at(p), 'base64')}`
const images = 'fastlane/metadata/android/en-US/images'
const ground = fs.readFileSync(at('app/src/main/res/values/colors.xml'), 'utf8').match(/icon_bg">(#\w+)/)[1]
const mark = [...fs.readFileSync(at('app/src/main/res/drawable/ic_foreground.xml'), 'utf8').matchAll(/fillColor="(#\w+)" android:pathData="([^"]+)"/g)].map(([, c, d]) => `<path fill="${c}" d="${d}"/>`).join('')
const screen = name => data(`app/build/screens/${name}.png`, 'image/png')
const shots = [
  ['A gentle nudge<br>to say hello', 'home'], ['See when you<br>were last in touch', 'person-history'], ['Choose a rhythm<br>that suits you', 'goal'],
  ['Birthdays and<br>holidays, too', 'home-birthdays'], ['Make plans<br>to meet up', 'person-planned'], ['You decide<br>what it can see', 'setup-all'],
]
const stars = [[70, 70, 4], [165, 38, 2.5], [300, 60, 3], [395, 40, 2], [35, 190, 2.5], [470, 110, 4], [590, 55, 2.5], [700, 85, 2], [815, 45, 4], [930, 90, 2.5], [985, 200, 3.5], [890, 175, 2], [48, 330, 3], [105, 430, 2], [950, 330, 2], [975, 440, 3], [860, 455, 2]]
const style = `<style>@font-face{font-family:F;src:url(${data('app/src/main/res/font/figtree.ttf', 'font/ttf')});font-weight:300 900}*{box-sizing:border-box}body{margin:0;font-family:F;overflow:hidden}</style>`

const pages = [
  [`${images}/icon.png`, 512, 512, `<svg width=512 height=512 viewBox="18 18 72 72" style="display:block;background:${ground}">${mark}</svg>`],
  [`${images}/featureGraphic.png`, 1024, 500, `<body style="background:${ground};color:#fff"><svg width=1024 height=500 style="position:absolute">
    ${stars.map(([x, y, r], i) => `<ellipse cx=${x} cy=${y} rx=${r} ry=${r * 0.92} transform="rotate(${i * 47} ${x} ${y})" fill="#FFB95C"/>`).join('')}
    <svg x=60 y=57 width=340 height=340 viewBox="24 21 60 60">${mark}</svg></svg>
    <div style="position:absolute;left:440px;top:125px"><div style="font:600 112px/130px F;letter-spacing:-2px">Closer</div><div style="font:400 38px/49px F;color:#F8DDF1;margin-top:12px">Stay close to<br>friends and family</div></div>`],
  ...shots.map(([title, name], i) => [`${images}/phoneScreenshots/${i + 1}.png`, 1080, 1920, `<body style="background:#EFDCEB">
    <div style="font:600 86px/100px F;letter-spacing:-1px;color:#3C1B38;text-align:center;padding-top:96px">${title}</div>
    <div style="margin:68px auto 0;width:830px;height:1700px;border:14px solid #2A1428;border-radius:76px;overflow:hidden"><img src="${screen(name)}" style="width:802px;display:block"></div>`]),
  ['docs/screens.png', 1728, 853, `<body style="background:#8C8C8C;display:flex;gap:16px">${['home', 'home-quiet-2', 'person', 'home-dark'].map(n => `<img src="${screen(n)}" width=420 height=853>`).join('')}`],
]
;(async () => {
  const browser = await chromium.launch()
  await Promise.all(pages.map(async ([file, width, height, html]) => {
    const page = await browser.newPage({ viewport: { width, height } })
    await page.setContent(`<!DOCTYPE html>${style}${html}`)
    await page.evaluate(() => document.fonts.ready)
    await page.screenshot({ path: at(file) })
  }))
  await browser.close()
})()
