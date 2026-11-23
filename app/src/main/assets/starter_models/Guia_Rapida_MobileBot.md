# Guía Rápida de MobileBot

## 1. Chat y Bots con Personalidad
MobileBot incluye agentes configurables como MobileBot, Coder y Diseñador. Cada bot tiene un avatar procedural ligero de ~202 KB que reacciona a su estado real (`thinking`, `searching`, `coding`, `alerting`) y recuerda lecciones aprendidas de tus sesiones.

## 2. RAG Local de Libros (PDF, EPUB, Markdown)
Puedes subir tus propios libros PDF, apuntes Markdown o libros EPUB desde la pestaña Libros. Todo se divide página por página en fragmentos indexados con búsqueda híbrida BM25 más vectores de 384 dimensiones guardados en SQLite v2, devolviendo respuestas con citas exactas `[Libro · p.X]`, tarjetas de estudio al toque y cuestionarios Quiz.

## 3. Creación Visual y Voz Hands-Free
La pestaña Crear permite generar bocetos 256px en modo rápido preinstalado o usar modelos descargables SDXS y SD 1.5 LCM con intercambio automático de memoria (Single-Heavy-Slot) para evitar cierres por falta de RAM en celulares de 4 GB.
