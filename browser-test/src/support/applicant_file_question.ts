import {Buffer} from 'buffer'
import {expect} from './civiform_fixtures'
import {Page} from '@playwright/test'

/** Class for working with the file upload question that applicants see. */
export class ApplicantFileQuestion {
  private fileSelectionErrorLocator = '[data-fileupload-error="required"]'
  private fileTooLargeErrorLocator = '[data-fileupload-error="too-large"]'
  private uploadFailedErrorLocator = '[data-fileupload-error="request-failed"]'
  private fileLimitErrorLocator = '[data-fileupload-error="file-limit-reached"]'
  private continueButtonLocator = '#fileupload-continue-button'
  private continueFormLocator = '#cf-fileupload-continue-form'
  private skipButtonLocator = '#fileupload-skip-button'
  private deleteButtonLocator = '#fileupload-delete-button'
  private questionErrorLocator = '.cf-question-error-message'

  private page!: Page

  constructor(page: Page) {
    this.page = page
  }

  async expectQuestionErrorShown() {
    await expect(
      this.page.locator(this.questionErrorLocator).first(),
    ).toBeVisible()
  }

  /** The file upload question with the given text, so a screen can have more than one. */
  private questionContainer(questionText: string) {
    return this.page
      .locator('.cf-question-fileupload')
      .filter({hasText: questionText})
  }

  /** The red bar on the question and aria-invalid on the file input, set when the server shows errors. */
  async expectQuestionMarkedInvalid(questionText: string) {
    const question = this.questionContainer(questionText)
    await expect(question).toHaveClass(/cf-question-field-with-error/)
    await expect(question.locator('input[type=file]')).toHaveAttribute(
      'aria-invalid',
      'true',
    )
  }

  async expectQuestionNotMarkedInvalid(questionText: string) {
    const question = this.questionContainer(questionText)
    await expect(question).not.toHaveClass(/cf-question-field-with-error/)
    await expect(question.locator('input[type=file]')).not.toHaveAttribute(
      'aria-invalid',
      'true',
    )
  }

  async expectQuestionErrorHidden() {
    await expect(
      this.page.locator(this.questionErrorLocator).filter({visible: true}),
    ).toHaveCount(0)
  }

  async expectFileSelectionErrorHidden() {
    await expect(this.page.locator(this.fileSelectionErrorLocator)).toBeHidden()
  }

  async expectFileTooLargeErrorShown() {
    await expect(this.page.locator(this.fileTooLargeErrorLocator)).toBeVisible()
  }

  async expectFileTooLargeErrorHidden() {
    await expect(this.page.locator(this.fileTooLargeErrorLocator)).toBeHidden()
  }

  /** Chooses a file in the file upload question with the given text, without waiting for the upload. */
  async chooseFileInQuestion(
    questionText: string,
    file: {name: string; mimeType: string; buffer: Buffer},
  ) {
    await this.page.getByLabel(questionText).setInputFiles(file)
  }

  /** The container of the file upload question with the given text. */
  private questionContainer(questionText: string) {
    return this.page
      .locator('[data-cf-file-upload-container]')
      .filter({hasText: questionText})
  }

  async expectFileNameInQuestion(questionText: string, fileName: string) {
    await expect(
      this.questionContainer(questionText).getByText(fileName),
    ).toBeVisible()
  }

  async expectFileNameNotInQuestion(questionText: string, fileName: string) {
    await expect(
      this.questionContainer(questionText).getByText(fileName),
    ).toHaveCount(0)
  }

  async expectUploadFailedErrorShownInQuestion(questionText: string) {
    await expect(
      this.questionContainer(questionText).locator(
        this.uploadFailedErrorLocator,
      ),
    ).toBeVisible()
  }

  async expectUploadFailedErrorHiddenInQuestion(questionText: string) {
    await expect(
      this.questionContainer(questionText).locator(
        this.uploadFailedErrorLocator,
      ),
    ).toBeHidden()
  }

  async expectUploadFailedErrorShown() {
    await expect(this.page.locator(this.uploadFailedErrorLocator)).toBeVisible()
  }

  async expectUploadFailedErrorHidden() {
    await expect(this.page.locator(this.uploadFailedErrorLocator)).toBeHidden()
  }

  async expectFileLimitErrorShown() {
    await expect(this.page.locator(this.fileLimitErrorLocator)).toBeVisible()
  }

  async expectFileLimitErrorHidden() {
    await expect(this.page.locator(this.fileLimitErrorLocator)).toBeHidden()
  }

  async expectLegacyFileLimitErrorShown() {
    await expect(
      this.page.locator('#cf-fileupload-file-limit-reached-error'),
    ).toBeVisible()
  }

  async expectLegacyFileLimitErrorHidden() {
    await expect(
      this.page.locator('#cf-fileupload-file-limit-reached-error'),
    ).toBeHidden()
  }

  async expectLegacyFileTooLargeErrorShown() {
    await expect(
      this.page.locator('#cf-fileupload-too-large-error'),
    ).toBeVisible()
  }

  async expectLegacyFileTooLargeErrorHidden() {
    await expect(
      this.page.locator('#cf-fileupload-too-large-error'),
    ).toBeHidden()
  }

  async expectFileNameDisplayed(fileName: string) {
    await expect(this.page.locator('body')).toContainText(fileName)
  }

  async expectFileNameCount(fileName: string, count: number) {
    await expect(
      this.page
        .getByRole('list', {name: 'Uploaded files'})
        .locator('li')
        .filter({hasText: fileName}),
    ).toHaveCount(count)
  }

  async expectHasSkipButton() {
    await expect(this.page.locator(this.skipButtonLocator)).toBeVisible()
  }

  async expectNoSkipButton() {
    await expect(this.page.locator(this.skipButtonLocator)).toBeHidden()
  }

  async expectFileInputEnabled() {
    await expect(this.page.locator('input[type="file"]')).toBeEnabled()
  }

  async expectFileInputDisabled() {
    await expect(this.page.locator('input[type="file"]')).toBeDisabled()
  }

  async expectFileInputFocused() {
    await expect(this.page.locator('input[type="file"]')).toBeFocused()
  }

  async clickSkip() {
    await this.page.locator(this.skipButtonLocator).click()
  }

  async expectHasContinueButton() {
    await expect(this.page.locator(this.continueButtonLocator)).toBeVisible()
  }

  async expectNoContinueButton() {
    await expect(this.page.locator(this.continueButtonLocator)).toBeHidden()
  }

  // The Continue button has form="cf-fileupload-continue-form".
  async expectHasContinueForm() {
    await expect(this.page.locator(this.continueFormLocator)).toBeAttached()
  }

  async expectNoContinueForm() {
    await expect(this.page.locator(this.continueFormLocator)).not.toBeAttached()
  }

  async clickContinue() {
    await this.page.locator(this.continueButtonLocator).click()
  }

  async expectHasDeleteButton() {
    await expect(this.page.locator(this.deleteButtonLocator)).toBeVisible()
  }

  async expectNoDeleteButton() {
    await expect(this.page.locator(this.deleteButtonLocator)).toBeHidden()
  }

  async clickDelete() {
    await this.page.locator(this.deleteButtonLocator).click()
  }

  /**
   * @deprecated To be removed when client side file upload end of life
   */
  async removeFileUploadLegacy(fileName: string) {
    await this.page
      .getByRole('list', {name: 'Uploaded files'})
      .locator('li')
      .filter({hasText: fileName})
      .getByText('Remove File')
      .click()
  }

  async removeFileUpload(fileName: string) {
    await this.page
      .getByRole('list', {name: 'Uploaded files'})
      .locator('li')
      .filter({hasText: fileName})
      .getByRole('button', {name: `Remove ${fileName} file`})
      .click()
  }
}
