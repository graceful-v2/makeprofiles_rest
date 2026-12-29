# Local resume tools

Authenticated users can import text-based PDF and DOCX files up to 5 MB. The importer returns editable fields and preserves unstructured history for review. It accepts PDFs up to 30 pages and limits extracted text to 120,000 characters. Users should review all imported details.

Image-only PDFs can use a locally installed Tesseract executable. Set `MAKEPROFILES_TESSERACT` to its absolute executable path in the REST service environment and install English language data. OCR is limited to three pages, with a 25-second timeout per page. Without configuration, the user receives a message asking for a text PDF or DOCX. Mixed PDFs extract their available text; image-only pages in a mixed document are not OCRed.

Writing suggestions default to local deterministic templates and text cleanup. No provider receives the writing context unless the user selects optional AI. The optional provider requires the existing career AI key and is subject to the daily limit. Suggestions require user review and do not invent experience.

PDF and editable DOCX downloads use the same purchased version and ownership checks. DOCX is a simple editable document generated from the saved snapshot; its layout can differ from the PDF template. No additional credit is charged for another download of the purchased version.
