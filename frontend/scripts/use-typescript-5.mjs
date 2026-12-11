// openapi-typescript 7.13 needs the classic TypeScript 5 compiler API, which
// TypeScript 7 (the native compiler the app builds with) no longer ships.
// This loader hook makes the bare "typescript" import resolve to the
// "typescript-5" npm alias for the codegen process only.
import { register } from 'node:module'

register(
  'data:text/javascript,' +
    encodeURIComponent(`
      export async function resolve(specifier, context, next) {
        if (specifier === 'typescript' || specifier.startsWith('typescript/')) {
          return next('typescript-5' + specifier.slice('typescript'.length), context)
        }
        return next(specifier, context)
      }
    `),
  import.meta.url,
)
