# Figma assets

Source: [File Box canvas](https://www.figma.com/design/RLvOGaeKSlhByCYeTILCNW/Untitled?node-id=0-1).

These SVG files are the original exports returned by Figma design context. Android uses rasterizations at 4× intrinsic size in `app/src/main/res/drawable-xxxhdpi/`, keeping the artwork local and preserving its aspect ratio.

| Design slot | Source | Rendered size |
| --- | --- | --- |
| Home menu | menu.svg | 24 dp |
| Composer attachment / send | attach.svg, send.svg | 18 dp |
| File badges | pdf.svg, zip.svg, jpg.svg | 22 dp inside 40 dp backgrounds |
| Attachment gallery | album.svg | 18 dp |
| Attachment camera | camera_outline.svg, camera_lens.svg | 15 × 13.5 dp and 6 dp inside an 18 dp slot |
| Sidebar device | avatar.svg, device.svg | 64 dp shadow asset around a 42 dp circle, 24 dp device |
| Sidebar settings | settings.svg | 24 dp |
| Settings navigation | back.svg | 32 dp |
| Server row | server.svg, edit.svg, trash.svg, add_server.svg | 24 dp, 20 dp, 20 dp, 20 dp |
| Sheet close | close.svg | 32 dp |
| Image preview | back_light.svg, download_light.svg | 32 dp |
| Text preview | copy.svg | 32 dp |

`camera.svg` is the empty parent export; the two child exports contain its visible artwork. Preview images and file/device/server names come from application data.

To regenerate a PNG with librsvg, preserve the source width/height and multiply both by four, for example:

```sh
rsvg-convert -w 96 -h 96 -o ../app/src/main/res/drawable-xxxhdpi/design_menu.png menu.svg
```
