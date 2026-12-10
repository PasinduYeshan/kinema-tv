// A QR code drawn on the TV, so a phone can open a link without typing it. The code
// is made here; nothing is sent anywhere.
import qrcode from 'qrcode-generator'
import { useMemo } from 'react'

export function QrCode({ text, size = 240 }: { text: string; size?: number }) {
  const cells = useMemo(() => {
    const qr = qrcode(0, 'M')
    qr.addData(text)
    qr.make()
    const n = qr.getModuleCount()
    const dark: [number, number][] = []
    for (let r = 0; r < n; r++) for (let c = 0; c < n; c++) if (qr.isDark(r, c)) dark.push([c, r])
    return { n, dark }
  }, [text])
  // A four-cell white border, which scanners need.
  const span = cells.n + 8
  return (
    <svg className="qr" width={size} height={size} viewBox={`-4 -4 ${span} ${span}`} shapeRendering="crispEdges" role="img" aria-label={text}>
      <rect x={-4} y={-4} width={span} height={span} fill="#fff" />
      <path d={cells.dark.map(([x, y]) => `M${x} ${y}h1v1h-1z`).join('')} fill="#000" />
    </svg>
  )
}
