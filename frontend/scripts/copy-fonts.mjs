// PDFs that rely on built-in fonts such as Helvetica need these files to render the same everywhere
import { cpSync } from 'node:fs'
cpSync('node_modules/pdfjs-dist/standard_fonts', 'public/fonts', { recursive: true })
