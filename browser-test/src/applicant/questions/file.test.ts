import {Buffer} from 'buffer'
import {test, expect} from '../../support/civiform_fixtures'
import {
  enableFeatureFlag,
  loginAsAdmin,
  logout,
  validateAccessibility,
  validateScreenshot,
  waitForPageJsLoad,
  loginAsTestUser,
} from '../../support'
import {waitForHtmxReady} from '../../support/wait'
import {SAMPLE_QUESTIONS} from '../../support/seeding'

test.describe('file upload applicant flow (feature flag enabled)', () => {
  test.beforeEach(async ({page}) => {
    await enableFeatureFlag(page, 'FILE_UPLOAD_QUESTION_IMPROVEMENTS_ENABLED')
  })

  test.describe('required file upload question', () => {
    const programName = 'Test program for single file upload'
    const fileUploadQuestionText = 'Upload anything from your computer'

    test.beforeEach(async ({page, adminPrograms, seeding}) => {
      await seeding.seedQuestions()
      await loginAsAdmin(page)

      await adminPrograms.addAndPublishProgramWithQuestions(
        [SAMPLE_QUESTIONS.fileUpload],
        programName,
      )

      await logout(page)
    })

    test('validate screenshot', async ({page, applicantQuestions}) => {
      await applicantQuestions.applyProgram(programName)

      await validateScreenshot(page.locator('main'), 'file-required')
    })

    test('does not show errors initially', async ({
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await applicantFileQuestion.expectFileSelectionErrorHidden()
      await applicantFileQuestion.expectFileTooLargeErrorHidden()
    })

    test('no continue button initially', async ({
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await applicantFileQuestion.expectNoContinueButton()
    })

    test('does not show skip button for required question', async ({
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await applicantFileQuestion.expectNoSkipButton()
    })

    test('can upload file', async ({
      page,
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await applicantQuestions.answerFileUploadQuestion('some file', 'file.pdf')

      await applicantFileQuestion.expectFileNameDisplayed('file.pdf')
      await validateScreenshot(page.locator('main'), 'file-uploaded')
    })

    test('back button', async ({applicantQuestions}) => {
      await applicantQuestions.applyProgram(programName)

      await applicantQuestions.clickBack()

      // Verify we're taken to the previous page, which is the review page.
      await applicantQuestions.expectReviewPage()
    })

    // After a file is uploaded, screen readers should announce the count of already-uploaded
    // files rather than the browser-native "No file selected" text.
    // The span is absent (not in DOM) with 0 files, present with singular text for 1 file,
    // and present with plural text for 2+ files.
    test('screen reader status reflects file count', async ({
      page,
      applicantQuestions,
    }) => {
      await applicantQuestions.applyProgram(programName)

      // Note: usa-sr-only hides elements via CSS (position/clip), not display:none,
      // so Playwright treats the span as visible even though it is visually hidden.
      const srStatus = page.locator('[id^="cf-fileupload-sr-status-"]')

      await test.step('Before upload: SR span is absent so browser uses native "No file selected"', async () => {
        await expect(srStatus).not.toBeAttached()
      })

      await test.step('After 1 file: SR span shows singular count', async () => {
        await applicantQuestions.answerFileUploadQuestion(
          'some file',
          'file.pdf',
        )
        await waitForHtmxReady(page)

        await expect(srStatus).toBeVisible()
        await expect(srStatus).toContainText('1 file already uploaded')
      })

      await test.step('After 2 files: SR span shows plural count', async () => {
        await applicantQuestions.answerFileUploadQuestion(
          'another file',
          'file2.pdf',
        )
        await waitForHtmxReady(page)

        await expect(srStatus).toBeVisible()
        await expect(srStatus).toContainText('2 files already uploaded')
      })
    })

    /** Regression test for https://github.com/civiform/civiform/issues/6516. */
    test('missing file error disappears when file uploaded', async ({
      page,
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      await applicantQuestions.applyProgram(programName)
      await applicantQuestions.clickContinue()

      await applicantFileQuestion.expectQuestionErrorShown()
      await applicantFileQuestion.expectQuestionMarkedInvalid(
        fileUploadQuestionText,
      )
      await validateAccessibility(page)

      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload.png',
      )

      await applicantFileQuestion.expectQuestionErrorHidden()
      await applicantFileQuestion.expectQuestionNotMarkedInvalid(
        fileUploadQuestionText,
      )
    })

    test('too large file error', async ({
      page,
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await test.step('Shows the maximum file size in the hint', async () => {
        await expect(
          page.getByText('Each file must be less than 100 MB.'),
        ).toBeVisible()
      })

      await test.step('Shows the accepted file types in the hint', async () => {
        await expect(
          page.getByText(/This question accepts .*PDF file types\./),
        ).toBeVisible()
      })

      await test.step('Shows error when file size is too large', async () => {
        await applicantQuestions.answerFileUploadQuestionWithMbSize(101)

        await applicantFileQuestion.expectFileTooLargeErrorShown()
        // An alert so screen readers announce the error.
        await expect(
          page.getByRole('alert').filter({hasText: 'Your file is too large'}),
        ).toBeVisible()
        await validateAccessibility(page)

        // Screen readers get the too-large error as a paragraph in the question.
        await expect(page.locator('.cf-question-fileupload')).toMatchAriaSnapshot(`
          - paragraph: /Error. Your file is too large\\. Please choose a file less than \\d+ MB\\./
        `)
      })

      await test.step('Cannot save file if too large', async () => {
        await applicantQuestions.clickContinue()

        // Verify the file isn't saved and we're still on the file upload question block
        await applicantQuestions.validateQuestionIsOnPage(
          fileUploadQuestionText,
        )
      })

      await test.step('Hides error when smaller file is uploaded', async () => {
        await applicantQuestions.answerFileUploadQuestionWithMbSize(100)

        await applicantFileQuestion.expectFileTooLargeErrorHidden()
      })
    })

    test('upload failed error', async ({
      page,
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await test.step('Shows the error, with its apostrophe, when the server rejects the file', async () => {
        await applicantQuestions.answerFileUploadQuestionWithMismatchedContent()

        await applicantFileQuestion.expectUploadFailedErrorShown()
        await expect(
          page.getByText("We couldn't upload your file. Please try again."),
        ).toBeVisible()
        await applicantFileQuestion.expectFileNameCount(
          'not-really-a-pdf.pdf',
          0,
        )
      })

      await test.step('Hides the error when a valid file is uploaded', async () => {
        await applicantQuestions.answerFileUploadQuestion(
          'some file',
          'file.pdf',
        )

        await applicantFileQuestion.expectUploadFailedErrorHidden()
        await applicantFileQuestion.expectFileNameDisplayed('file.pdf')
      })
    })

    test('a long file name with no spaces is not cut off on a narrow screen', async ({
      page,
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      const longFileName = `${'abcdefghij'.repeat(10)}.pdf`
      await page.setViewportSize({width: 375, height: 812})
      await applicantQuestions.applyProgram(programName)

      await applicantQuestions.answerFileUploadQuestion(
        'some file',
        longFileName,
      )
      await applicantFileQuestion.expectFileNameDisplayed(longFileName)

      const fileName = page
        .getByRole('list', {name: 'Uploaded files'})
        .locator('li span')
        .first()
      // A name that is cut off is wider than the box it sits in.
      await expect
        .poll(() => fileName.evaluate((el) => el.scrollWidth <= el.clientWidth))
        .toBe(true)
    })

    test('a stalled upload gives up with an error and frees the screen', async ({
      page,
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      await applicantQuestions.applyProgram(programName)
      await waitForHtmxReady(page)

      // The storage call neither finishes nor fails: the request is never answered. A fake clock
      // lets the test pass the stall limit without waiting for it.
      await page.clock.install()
      let releaseUpload = () => {}
      const uploadHeld = new Promise<void>((resolve) => {
        releaseUpload = resolve
      })
      await page.route('**/hx/selectFileForUpload', async (route) => {
        await uploadHeld
        await route.abort()
      })

      await test.step('Shows Uploading and disables navigation while the upload is stalled', async () => {
        await applicantFileQuestion.chooseFileInQuestion(
          fileUploadQuestionText,
          {
            name: 'stalled.pdf',
            mimeType: 'application/pdf',
            buffer: Buffer.from('%PDF-1.4\n% stalled\n%%EOF\n'),
          },
        )
        await expect(page.locator('.cf-file-upload-in-progress')).toHaveCount(1)
        await expect(
          page
            .locator('.cf-disable-when-uploading[aria-disabled="true"]')
            .first(),
        ).toBeAttached()
      })

      await test.step('Gives up with the upload failed error and enables navigation again', async () => {
        await page.clock.runFor(61_000)

        await applicantFileQuestion.expectUploadFailedErrorShown()
        await expect(page.locator('.cf-file-upload-in-progress')).toHaveCount(0)
        await expect(
          page.locator('.cf-disable-when-uploading[aria-disabled="true"]'),
        ).toHaveCount(0)
      })

      releaseUpload()
    })

    test('has no accessibility violations', async ({
      page,
      applicantQuestions,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await expect(page.locator('input[type="file"]')).toHaveAttribute(
        'aria-required',
      )
      await validateAccessibility(page)
    })

    test('file input is named by the question and keeps the USWDS instructions', async ({
      page,
      applicantQuestions,
    }) => {
      await applicantQuestions.applyProgram(programName)

      // The question title comes first, then USWDS's "Drag file here..." aria-label.
      const fileInput = page.locator('input[type="file"]')
      await expect(fileInput).toHaveAccessibleName(
        /^Upload anything from your computer.*Drag file here or choose from folder$/,
      )
      await expect(fileInput).toHaveAccessibleDescription(
        /^help text.*Each file must be less than 100 MB\. This question accepts .*PDF file types\./,
      )
    })

    test('re-answering question shows continue button but no delete button', async ({
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      // Answer the file upload question
      await applicantQuestions.applyProgram(programName)
      await applicantQuestions.answerFileUploadQuestion(
        'some text',
        'testFileName.pdf',
      )
      await applicantQuestions.clickContinue()

      // Re-open the file upload question
      await applicantQuestions.expectReviewPage()
      await applicantQuestions.editQuestionFromReviewPage(
        fileUploadQuestionText,
      )

      // A required file upload question should never show a Delete button
      await applicantFileQuestion.expectNoDeleteButton()
    })

    // Regression test for https://github.com/civiform/civiform/issues/6221.
    test('can replace file', async ({
      applicantQuestions,
      applicantFileQuestion,
      page,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload.png',
      )
      await waitForHtmxReady(page)
      await applicantFileQuestion.expectFileNameDisplayed('file-upload.png')

      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload-second.png',
      )
      await waitForHtmxReady(page)
      await applicantFileQuestion.expectFileNameDisplayed(
        'file-upload-second.png',
      )

      await applicantQuestions.clickContinue()

      await applicantQuestions.expectReviewPage()
      await applicantQuestions.expectQuestionAnsweredOnReviewPage(
        fileUploadQuestionText,
        'file-upload-second.png',
      )
    })

    test('can download file content', async ({applicantQuestions, page}) => {
      await applicantQuestions.applyProgram(programName)
      const fileName = 'file.pdf'
      const fileContent =
        '%PDF-1.4\n' +
        '1 0 obj\n' +
        '<< /Type /Catalog >>\n' +
        'endobj\n' +
        'trailer\n' +
        '<<>>\n' +
        '%%EOF\n' +
        'some sample text'
      await applicantQuestions.answerFileUploadQuestion(fileContent, fileName)
      await waitForHtmxReady(page)
      await applicantQuestions.clickContinue()

      const downloadedFileContent =
        await applicantQuestions.downloadFileFromUploadPage(fileName)
      expect(downloadedFileContent).toEqual(fileContent)
    })

    test('re-answering question shows previously uploaded file name on review and block pages', async ({
      page,
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      // Answer the file upload question
      await applicantQuestions.applyProgram(programName)
      await applicantQuestions.answerFileUploadQuestion(
        'some text',
        'testFileName.pdf',
      )
      await applicantQuestions.clickContinue()

      // Verify the previously uploaded file name is shown on the review page
      await applicantQuestions.expectReviewPage()
      await applicantQuestions.expectQuestionAnsweredOnReviewPage(
        fileUploadQuestionText,
        'testFileName.pdf',
      )

      // Re-open the file upload question
      await applicantQuestions.editQuestionFromReviewPage(
        fileUploadQuestionText,
      )

      // Verify the previously uploaded file name is shown on the block page
      await applicantFileQuestion.expectFileNameDisplayed('testFileName.pdf')
      await validateScreenshot(
        page.locator('main'),
        'file-required-re-answered',
      )
    })
  })

  test.describe('test multiple file upload with max files', () => {
    const programName = 'Test program for multiple file upload'
    const fileUploadQuestionText = 'Required file upload question'

    test('shows error when uploading more than max files', async ({
      applicantQuestions,
      applicantFileQuestion,
      page,
      adminQuestions,
      adminPrograms,
    }) => {
      await test.step('Add file upload question and publish', async () => {
        await loginAsAdmin(page)

        await adminQuestions.addFileUploadQuestion({
          questionName: 'file-upload-test-q',
          questionText: fileUploadQuestionText,
          maxFiles: 2,
        })
        await adminPrograms.addAndPublishProgramWithQuestions(
          ['file-upload-test-q'],
          programName,
        )

        await logout(page)
      })

      await applicantQuestions.applyProgram(programName)

      await test.step('Adding more files than maximum shows error message', async () => {
        await applicantQuestions.answerFileUploadQuestionFromAssets(
          'file-upload.png',
        )
        await applicantQuestions.answerFileUploadQuestionFromAssets(
          'file-upload-second.png',
        )
        await applicantQuestions.answerFileUploadQuestionFromAssets(
          'file-upload-third.png',
        )
        await applicantFileQuestion.expectFileLimitErrorShown()
        await applicantFileQuestion.expectFileInputFocused()

        await applicantFileQuestion.expectFileNameDisplayed('file-upload.png')
        await applicantFileQuestion.expectFileNameDisplayed(
          'file-upload-second.png',
        )

        await validateScreenshot(
          page.locator('.cf-question-fileupload'),
          'file-limit-error-message',
        )
      })

      await test.step('Removing a file removes file limit error', async () => {
        await applicantFileQuestion.removeFileUpload('file-upload.png')
        await waitForHtmxReady(page)
        await applicantFileQuestion.expectFileLimitErrorHidden()
      })

      await test.step("File limit error doesn't block continuing", async () => {
        await applicantQuestions.answerFileUploadQuestionFromAssets(
          'file-upload.png',
        )
        await applicantQuestions.answerFileUploadQuestionFromAssets(
          'file-upload-third.png',
        )
        await applicantFileQuestion.expectFileLimitErrorShown()

        await applicantQuestions.clickContinue()
        await applicantQuestions.expectReviewPage()
      })
    })

    test('two file upload questions on one screen keep their files separate', async ({
      page,
      applicantQuestions,
      applicantFileQuestion,
      adminQuestions,
      adminPrograms,
    }) => {
      const twoFilesProgramName = 'Test program with two file upload questions'
      const firstQuestionText = 'First document upload'
      const secondQuestionText = 'Second document upload'
      const pdf = (content: string) => ({
        mimeType: 'application/pdf',
        buffer: Buffer.from(`%PDF-1.4\n% ${content}\n%%EOF\n`),
      })

      await test.step('Add two file upload questions to one screen and publish', async () => {
        await loginAsAdmin(page)

        await adminQuestions.addFileUploadQuestion({
          questionName: 'first-file-upload',
          questionText: firstQuestionText,
        })
        await adminQuestions.addFileUploadQuestion({
          questionName: 'second-file-upload',
          questionText: secondQuestionText,
        })

        await adminPrograms.addProgram(twoFilesProgramName)
        await adminPrograms.editProgramBlockUsingSpec(twoFilesProgramName, {
          description: 'Two file uploads',
          questions: [
            {name: 'first-file-upload', isOptional: true},
            {name: 'second-file-upload', isOptional: true},
          ],
        })

        await adminPrograms.gotoAdminProgramsPage()
        await adminPrograms.publishProgram(twoFilesProgramName)
        await logout(page)
      })

      await applicantQuestions.applyProgram(twoFilesProgramName)

      await test.step('A file chosen while another question is still uploading goes to its own question', async () => {
        // Hold the first upload until the second one has been sent, so the first question's file is
        // still selected when the second upload starts.
        let releaseFirstUpload = () => {}
        const secondUploadSent = new Promise<void>((resolve) => {
          releaseFirstUpload = resolve
        })
        let uploadRequests = 0
        await page.route('**/hx/selectFileForUpload', async (route) => {
          uploadRequests++
          if (uploadRequests === 1) {
            await secondUploadSent
          } else {
            releaseFirstUpload()
          }
          await route.continue()
        })

        await applicantFileQuestion.chooseFileInQuestion(firstQuestionText, {
          name: 'first.pdf',
          ...pdf('first'),
        })
        await applicantFileQuestion.chooseFileInQuestion(secondQuestionText, {
          name: 'second.pdf',
          ...pdf('second'),
        })

        await applicantFileQuestion.expectFileNameInQuestion(
          firstQuestionText,
          'first.pdf',
        )
        await applicantFileQuestion.expectFileNameInQuestion(
          secondQuestionText,
          'second.pdf',
        )
        await applicantFileQuestion.expectFileNameNotInQuestion(
          secondQuestionText,
          'first.pdf',
        )
        await page.unroute('**/hx/selectFileForUpload')
        await waitForHtmxReady(page)
      })

      await test.step('A failed upload in one question does not stop another question uploading', async () => {
        await applicantFileQuestion.chooseFileInQuestion(firstQuestionText, {
          name: 'not-really-a-pdf.pdf',
          mimeType: 'application/pdf',
          buffer: Buffer.from('This is plain text, not a PDF.'),
        })
        await applicantFileQuestion.expectUploadFailedErrorShownInQuestion(
          firstQuestionText,
        )

        await applicantFileQuestion.chooseFileInQuestion(secondQuestionText, {
          name: 'after-failure.pdf',
          ...pdf('after failure'),
        })

        await applicantFileQuestion.expectFileNameInQuestion(
          secondQuestionText,
          'after-failure.pdf',
        )
        await applicantFileQuestion.expectUploadFailedErrorHiddenInQuestion(
          secondQuestionText,
        )
      })
    })

    test('shows correct hint text based on max files', async ({
      applicantQuestions,
      page,
      adminQuestions,
      adminPrograms,
    }) => {
      await test.step('Add file upload questions and publish', async () => {
        await loginAsAdmin(page)

        await adminQuestions.addFileUploadQuestion({
          questionName: 'file-upload-no-limit',
          questionText: fileUploadQuestionText,
        })

        await adminQuestions.addFileUploadQuestion({
          questionName: 'file-upload-limit',
          questionText: fileUploadQuestionText,
          maxFiles: 1,
        })

        await adminQuestions.addFileUploadQuestion({
          questionName: 'second-file-upload-limit',
          questionText: fileUploadQuestionText,
          maxFiles: 2,
        })

        await adminPrograms.addProgram(programName)

        await adminPrograms.editProgramBlockUsingSpec(programName, {
          description: 'File upload no limit',
          questions: [{name: 'file-upload-no-limit', isOptional: true}],
        })
        await adminPrograms.addProgramBlockUsingSpec(programName, {
          description: 'File upload with limit 1',
          questions: [{name: 'file-upload-limit', isOptional: true}],
        })
        await adminPrograms.addProgramBlockUsingSpec(programName, {
          description: 'File upload with limit 2',
          questions: [{name: 'second-file-upload-limit', isOptional: true}],
        })

        await adminPrograms.gotoAdminProgramsPage()
        await adminPrograms.publishProgram(programName)
        await logout(page)
      })

      await applicantQuestions.applyProgram(programName)

      await test.step('Check that text is correct for file upload with no limit set', async () => {
        await expect(
          page.getByText('Select one or more files', {exact: true}),
        ).toBeVisible()
        await applicantQuestions.clickContinue()
      })

      await test.step('Check that text is correct for file upload with a max of 1 file set', async () => {
        await expect(
          page.getByText('Select a file', {exact: true}),
        ).toBeVisible()
        await applicantQuestions.clickContinue()
      })

      await test.step('Check that text is correct for file upload with a max above 1 set', async () => {
        await expect(
          page.getByText('Select one or more files (maximum of 2)', {
            exact: true,
          }),
        ).toBeVisible()
      })
    })
  })

  test.describe('required file upload question with multiple file uploads', () => {
    const programName = 'Test program for multiple file upload'
    const fileUploadQuestionText = 'Upload anything from your computer'

    test.beforeEach(async ({page, adminPrograms, seeding}) => {
      await seeding.seedQuestions()
      await loginAsAdmin(page)

      await adminPrograms.addAndPublishProgramWithQuestions(
        [SAMPLE_QUESTIONS.fileUpload],
        programName,
      )

      await logout(page)
    })

    test('validate screenshot', async ({page, applicantQuestions}) => {
      await applicantQuestions.applyProgram(programName)

      await validateScreenshot(
        page.locator('main'),
        'file-required-multiple-uploads-enabled',
      )
    })

    test('does not show errors initially', async ({
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await applicantFileQuestion.expectFileSelectionErrorHidden()
      await applicantFileQuestion.expectFileTooLargeErrorHidden()
    })

    test('can upload multiple files', async ({
      page,
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await test.step('Upload two files', async () => {
        await applicantQuestions.answerFileUploadQuestionFromAssets(
          'file-upload.png',
        )
        await applicantFileQuestion.expectFileNameDisplayed('file-upload.png')

        await applicantQuestions.answerFileUploadQuestionFromAssets(
          'file-upload-second.png',
        )

        await applicantFileQuestion.expectFileNameDisplayed(
          'file-upload-second.png',
        )

        await validateScreenshot(
          page.locator('main'),
          'file-uploaded-multiple-files',
        )
      })

      await test.step('Upload long file name and validate mobile layout', async () => {
        await applicantQuestions.answerFileUploadQuestionFromAssets(
          'file-upload-veryverylongnamethatcouldcauserenderingissuesandhideremovefile.png',
        )

        await applicantFileQuestion.expectFileNameDisplayed(
          'file-upload-veryverylongnamethatcouldcauserenderingissuesandhideremovefile.png',
        )

        await waitForPageJsLoad(page)

        await validateScreenshot(
          page.locator('main'),
          'file-uploaded-very-long-name',
          {fullPage: false, mobileScreenshot: true},
        )
      })
    })

    test('too large file error', async ({
      page,
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await test.step('Shows error when file size is too large', async () => {
        await applicantQuestions.answerFileUploadQuestionWithMbSize(101)

        await applicantFileQuestion.expectFileTooLargeErrorShown()
        await validateAccessibility(page)
      })

      await test.step('Cannot save file if too large', async () => {
        await applicantQuestions.clickContinue()

        // Verify the file isn't saved and we're still on the file upload question block
        await applicantQuestions.validateQuestionIsOnPage(
          fileUploadQuestionText,
        )
      })

      await test.step('Hides error when smaller file is uploaded', async () => {
        await applicantQuestions.answerFileUploadQuestionWithMbSize(100)

        await applicantFileQuestion.expectFileTooLargeErrorHidden()
      })
    })

    test('has no accessibility violations', async ({
      page,
      applicantQuestions,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await validateAccessibility(page)
    })

    test('can remove last file of a required question and show error', async ({
      page,
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload.png',
      )
      await waitForHtmxReady(page)
      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload-second.png',
      )
      await waitForHtmxReady(page)

      await applicantFileQuestion.removeFileUpload('file-upload.png')
      await waitForHtmxReady(page)

      await applicantFileQuestion.expectFileNameCount('file-upload.png', 0)

      await applicantFileQuestion.removeFileUpload('file-upload-second.png')
      await waitForHtmxReady(page)

      await applicantFileQuestion.expectFileNameCount(
        'file-upload-second.png',
        0,
      )

      await applicantQuestions.clickContinue()

      await applicantQuestions.expectRequiredQuestionError(
        '.cf-question-fileupload',
      )
    })

    test('review page renders correctly', async ({
      page,
      applicantQuestions,
    }) => {
      await applicantQuestions.applyProgram(programName)
      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload.png',
      )
      await waitForHtmxReady(page)
      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload-second.png',
      )
      await waitForHtmxReady(page)

      // there is a "review and exit" button
      await applicantQuestions.clickReview()

      await applicantQuestions.expectQuestionAnsweredOnReviewPage(
        fileUploadQuestionText,
        'file-upload.png',
      )

      await applicantQuestions.expectQuestionAnsweredOnReviewPage(
        fileUploadQuestionText,
        'file-upload-second.png',
      )
      await validateScreenshot(page.locator('main'), 'file-uploaded-review')
    })

    test('can download file content', async ({applicantQuestions, page}) => {
      await applicantQuestions.applyProgram(programName)
      const file1Name = 'file1.pdf'
      const file2Name = 'file2.pdf'
      const file1Content =
        '%PDF-1.4\n' +
        '1 0 obj\n' +
        '<< /Type /Catalog >>\n' +
        'endobj\n' +
        'trailer\n' +
        '<<>>\n' +
        '%%EOF\n' +
        'file 1 content'
      const file2Content =
        '%PDF-1.4\n' +
        '1 0 obj\n' +
        '<< /Type /Catalog >>\n' +
        'endobj\n' +
        'trailer\n' +
        '<<>>\n' +
        '%%EOF\n' +
        'file 2 content'
      await applicantQuestions.answerFileUploadQuestion(file1Content, file1Name)
      await waitForHtmxReady(page)
      await applicantQuestions.answerFileUploadQuestion(file2Content, file2Name)
      await waitForHtmxReady(page)

      await applicantQuestions.clickContinue()

      expect(
        await applicantQuestions.downloadFileFromUploadPage(file1Name),
      ).toEqual(file1Content)
      expect(
        await applicantQuestions.downloadFileFromUploadPage(file2Name),
      ).toEqual(file2Content)
    })

    test('re-answering question shows previously uploaded file name on review and block pages', async ({
      applicantQuestions,
      applicantFileQuestion,
      page,
    }) => {
      // Answer the file upload question
      await applicantQuestions.applyProgram(programName)
      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload.png',
      )
      await applicantQuestions.clickContinue()

      // Verify the previously uploaded file name is shown on the review page
      await applicantQuestions.expectReviewPage()
      await applicantQuestions.expectQuestionAnsweredOnReviewPage(
        fileUploadQuestionText,
        'file-upload.png',
      )

      // Re-open the file upload question
      await applicantQuestions.editQuestionFromReviewPage(
        fileUploadQuestionText,
      )

      // Verify the previously uploaded file name is shown on the block page
      await applicantFileQuestion.expectFileNameDisplayed('file-upload.png')
      await validateScreenshot(
        page.locator('main'),
        'file-optional-re-answered',
      )
    })

    test('uploading duplicate file appends suffix', async ({
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload.png',
      )
      await applicantFileQuestion.expectFileNameCount('file-upload.png', 1)

      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload.png',
      )
      await applicantFileQuestion.expectFileNameCount('file-upload.png', 1)
      await applicantFileQuestion.expectFileNameCount('file-upload-2.png', 1)
    })

    test('can remove files', async ({
      page,
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload.png',
      )
      await waitForHtmxReady(page)
      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload-second.png',
      )
      await waitForHtmxReady(page)

      await applicantFileQuestion.removeFileUpload('file-upload.png')
      await waitForHtmxReady(page)

      await applicantFileQuestion.expectFileNameCount('file-upload.png', 0)

      await applicantFileQuestion.removeFileUpload('file-upload-second.png')
      await waitForHtmxReady(page)

      await applicantFileQuestion.expectFileNameCount(
        'file-upload-second.png',
        0,
      )
    })

    test('remove file buttons are tall enough to tap on a tablet', async ({
      page,
      applicantQuestions,
    }) => {
      await page.setViewportSize({width: 768, height: 1024})
      await applicantQuestions.applyProgram(programName)

      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload.png',
      )
      await waitForHtmxReady(page)
      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload-second.png',
      )
      await waitForHtmxReady(page)

      const removeButtons = page
        .getByRole('list', {name: 'Uploaded files'})
        .getByRole('button')
      await expect(removeButtons).toHaveCount(2)
      // 44 px is the touch target size the team uses.
      for (const removeButton of await removeButtons.all()) {
        await expect(removeButton).toBeVisible()
        const box = await removeButton.boundingBox()
        expect(box?.height ?? 0).toBeGreaterThanOrEqual(44)
      }

      // Each file name sits level with its button, not above it.
      const rows = page
        .getByRole('list', {name: 'Uploaded files'})
        .locator('li')
      for (const row of await rows.all()) {
        const name = row.locator('span').first()
        const button = row.getByRole('button')
        await expect(name).toBeVisible()
        await expect(button).toBeVisible()
        const nameBox = await name.boundingBox()
        const buttonBox = await button.boundingBox()
        const middle = (box: {y: number; height: number} | null) =>
          (box?.y ?? 0) + (box?.height ?? 0) / 2
        expect(
          Math.abs(middle(nameBox) - middle(buttonBox)),
        ).toBeLessThanOrEqual(2)
      }
    })

    /** Regression test for https://github.com/civiform/civiform/issues/14778. */
    test('a failed upload shows one selected file entry after earlier uploads', async ({
      page,
      applicantQuestions,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload.png',
      )
      await waitForHtmxReady(page)
      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload-second.png',
      )
      await waitForHtmxReady(page)

      await applicantQuestions.answerFileUploadQuestionWithMismatchedContent()

      await expect(
        page.locator('.usa-file-input__preview-heading'),
      ).toHaveCount(1)
    })

    test('remove button has correct aria-label', async ({
      applicantQuestions,
      page,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload.png',
      )
      await waitForHtmxReady(page)
      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload-second.png',
      )
      await waitForHtmxReady(page)

      await expect(page.getByText('file-upload.png')).toBeVisible()
      await expect(page.getByText('file-upload-second.png')).toBeVisible()

      const fileListItem = page
        .getByRole('list', {name: 'Uploaded files'})
        .locator('li')

      await expect(
        fileListItem
          .filter({hasText: 'file-upload.png'})
          .getByRole('button', {name: 'Remove file-upload.png file'}),
      ).toBeVisible()

      await expect(
        fileListItem
          .filter({hasText: 'file-upload-second.png'})
          .getByRole('button', {name: 'Remove file-upload-second.png file'}),
      ).toBeVisible()
    })
  })

  // Optional file upload.
  test.describe('optional file upload question', () => {
    const programName = 'Test program for optional file upload'
    const fileUploadQuestionText = 'Upload anything from your computer'

    test.beforeEach(async ({page, adminPrograms, seeding}) => {
      await seeding.seedQuestions()
      await loginAsAdmin(page)

      await adminPrograms.addProgram(programName)
      await adminPrograms.editProgramBlockWithOptional(
        programName,
        'Optional question block',
        [],
        SAMPLE_QUESTIONS.fileUpload, // optional
      )
      await adminPrograms.publishAllDrafts()

      await logout(page)
    })

    test('validate screenshot', async ({page, applicantQuestions}) => {
      await applicantQuestions.applyProgram(programName)

      await validateScreenshot(page.locator('main'), 'file-optional')
    })

    test('with missing file can be skipped', async ({applicantQuestions}) => {
      await applicantQuestions.applyProgram(programName)

      // When the applicant clicks "Continue"
      await applicantQuestions.clickContinue()

      // Then the question is skipped because file upload question is optional
      // Verify we're taken to the next page (which is the review page
      // since this program only has one block)
      await applicantQuestions.expectReviewPage()
      await applicantQuestions.submitFromReviewPage()
    })

    test('can upload file', async ({
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await applicantQuestions.answerFileUploadQuestion('some file', 'file.pdf')

      await applicantFileQuestion.expectFileNameDisplayed('file.pdf')
    })

    test('can submit application', async ({applicantQuestions}) => {
      await applicantQuestions.applyProgram(programName)
      await applicantQuestions.answerFileUploadQuestion('some sample text')
      await applicantQuestions.clickContinue()

      // Verify we can submit the application
      await applicantQuestions.expectReviewPage()
      await applicantQuestions.submitFromReviewPage()
    })

    test('has no accessibility violations', async ({
      page,
      applicantQuestions,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await validateAccessibility(page)
    })

    test('can replace file', async ({
      page,
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload.png',
      )
      await waitForHtmxReady(page)
      await applicantFileQuestion.expectFileNameDisplayed('file-upload.png')

      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload-second.png',
      )
      await waitForHtmxReady(page)
      await applicantFileQuestion.expectFileNameDisplayed(
        'file-upload-second.png',
      )

      await applicantQuestions.clickContinue()

      await applicantQuestions.expectReviewPage()
      await applicantQuestions.expectQuestionAnsweredOnReviewPage(
        fileUploadQuestionText,
        'file-upload-second.png',
      )
    })

    test('can download file content', async ({applicantQuestions, page}) => {
      await applicantQuestions.applyProgram(programName)
      const fileName = 'file.pdf'
      const fileContent =
        '%PDF-1.4\n' +
        '1 0 obj\n' +
        '<< /Type /Catalog >>\n' +
        'endobj\n' +
        'trailer\n' +
        '<<>>\n' +
        '%%EOF\n' +
        'some sample text'
      await applicantQuestions.answerFileUploadQuestion(fileContent, fileName)
      await waitForHtmxReady(page)
      await applicantQuestions.clickContinue()

      const downloadedFileContent =
        await applicantQuestions.downloadFileFromUploadPage(fileName)
      expect(downloadedFileContent).toEqual(fileContent)
    })

    test('re-answering question shows previously uploaded file name on review and block pages', async ({
      page,
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      // Answer the file upload question
      await applicantQuestions.applyProgram(programName)
      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload.png',
      )
      await waitForHtmxReady(page)
      await applicantQuestions.clickContinue()

      // Verify the previously uploaded file name is shown on the review page
      await applicantQuestions.expectReviewPage()
      await applicantQuestions.expectQuestionAnsweredOnReviewPage(
        fileUploadQuestionText,
        'file-upload.png',
      )

      // Re-open the file upload question
      await applicantQuestions.editQuestionFromReviewPage(
        fileUploadQuestionText,
      )

      // Verify the previously uploaded file name is shown on the block page
      await applicantFileQuestion.expectFileNameDisplayed('file-upload.png')
    })

    test('re-answering question shows continue and delete buttons', async ({
      page,
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      // Answer the file upload question
      await applicantQuestions.applyProgram(programName)
      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload.png',
      )
      await waitForHtmxReady(page)
      await applicantQuestions.clickContinue()

      // Re-open the file upload question
      await applicantQuestions.expectReviewPage()
      await applicantQuestions.editQuestionFromReviewPage(
        fileUploadQuestionText,
      )

      await expect(page.getByRole('button', {name: 'Continue'})).toBeVisible()
      await applicantFileQuestion.expectFileNameDisplayed('file-upload.png')
      await expect(
        page.getByRole('button', {name: 'Remove file-upload.png file'}),
      ).toBeVisible()
    })

    test('delete button removes file', async ({
      page,
      applicantQuestions,
      applicantFileQuestion,
    }) => {
      // Answer the file upload question
      await applicantQuestions.applyProgram(programName)
      await applicantQuestions.answerFileUploadQuestionFromAssets(
        'file-upload.png',
      )
      await waitForHtmxReady(page)
      await applicantQuestions.clickContinue()

      // Re-open the file upload question
      await applicantQuestions.expectReviewPage()
      await applicantQuestions.editQuestionFromReviewPage(
        fileUploadQuestionText,
      )

      await applicantFileQuestion.removeFileUpload('file-upload.png')
      await waitForHtmxReady(page)

      await applicantQuestions.clickContinue()
      await applicantQuestions.expectReviewPage()

      // Verify the file was deleted so the file upload question is now unanswered
      await applicantQuestions.validateNoPreviouslyAnsweredTextFileUpload(
        fileUploadQuestionText,
      )
    })
  })

  /**
   * Tests for buttons on the file upload question.
   *
   * For each button, we test:
   *   1) Don't upload a file, click button
   *   2) Upload a file, click button
   *
   * Note that the optional file upload question has two additional buttons,
   * Skip and Delete. Tests for those buttons are in the
   * 'optional file upload question' test.describe section.
   */
  test.describe('buttons', () => {
    const programName = 'Test program for file upload buttons'
    const emailQuestionText = 'What is your email?'
    const fileUploadQuestionText = 'Upload anything from your computer'
    const numberQuestionText = 'How many pets do you have?'

    test.beforeEach(async ({page, adminPrograms, seeding}) => {
      await seeding.seedQuestions()
      await loginAsAdmin(page)

      // Create a program with 3 blocks:
      // - Block 1: Optional email question
      // - Block 2: Required file upload question
      // - Block 3: Optional number question
      // Having blocks before and after the file upload question lets us verify
      // the previous and next buttons work correctly.
      // Making the questions optional lets us click "Review" and "Previous"
      // without seeing the "error saving answers" modal, since that modal will
      // trigger if there are validation errors (like missing required questions).
      await adminPrograms.addProgram(programName)
      await adminPrograms.editProgramBlockWithOptional(
        programName,
        'Email block',
        [],
        SAMPLE_QUESTIONS.email,
      )

      await adminPrograms.addProgramBlock(programName, 'File upload block', [
        SAMPLE_QUESTIONS.fileUpload,
      ])

      await adminPrograms.addProgramBlock(programName)
      await adminPrograms.goToBlockInProgram(programName, 'Screen 3')
      await adminPrograms.editProgramBlockWithOptional(
        programName,
        'Number block',
        [],
        SAMPLE_QUESTIONS.number,
      )

      await adminPrograms.publishAllDrafts()
      await logout(page)
    })

    test.describe('review button', () => {
      test('clicking review without file redirects to review page', async ({
        applicantQuestions,
        applicantProgramOverview,
      }) => {
        await applicantQuestions.clickApplyProgramButton(programName)
        await applicantProgramOverview.startApplicationFromProgramOverviewPage(
          programName,
        )

        // Page through to get the file upload question.
        await applicantQuestions.clickContinue()

        // Then look for fileUploadQuestionText.
        await applicantQuestions.expectQuestionOnReviewPage(
          fileUploadQuestionText,
        )

        await applicantQuestions.clickReview()
        await applicantQuestions.expectReviewPage()
      })

      test('clicking review with file saves file and redirects to review page', async ({
        applicantQuestions,
        applicantProgramOverview,
      }) => {
        await applicantQuestions.clickApplyProgramButton(programName)
        await applicantProgramOverview.startApplicationFromProgramOverviewPage(
          programName,
        )

        // Advance past the email question.
        await applicantQuestions.expectQuestionOnReviewPage(emailQuestionText)

        await applicantQuestions.clickContinue()

        await applicantQuestions.expectQuestionOnReviewPage(
          fileUploadQuestionText,
        )

        await applicantQuestions.answerFileUploadQuestion(
          'some sample text',
          'sample.pdf',
        )

        await applicantQuestions.clickReview()

        // Verify we're taken to the review page
        await applicantQuestions.expectReviewPage()

        // Verify the file was saved
        await applicantQuestions.expectQuestionAnsweredOnReviewPage(
          fileUploadQuestionText,
          'sample.pdf',
        )
      })
    })

    test.describe('back button', () => {
      // TODO(9521): Reinstate test when #9521 is fixed.
      test('clicking back without file redirects to previous page', async ({
        applicantQuestions,
      }) => {
        await applicantQuestions.applyProgram(programName)
        await applicantQuestions.expectQuestionOnReviewPage(emailQuestionText)
        await applicantQuestions.clickContinue()

        await applicantQuestions.expectQuestionOnReviewPage(
          fileUploadQuestionText,
        )

        await applicantQuestions.clickBack()

        // Verify we're taken to the previous page, which has the email question
        await applicantQuestions.validateQuestionIsOnPage(emailQuestionText)
      })

      test('clicking back with file saves file and redirects to previous page', async ({
        applicantQuestions,
      }) => {
        await applicantQuestions.applyProgram(programName)
        await applicantQuestions.expectQuestionOnReviewPage(emailQuestionText)
        await applicantQuestions.clickContinue()

        await applicantQuestions.expectQuestionOnReviewPage(
          fileUploadQuestionText,
        )

        await applicantQuestions.answerFileUploadQuestion(
          'some sample text',
          'sample.pdf',
        )

        await applicantQuestions.clickBack()

        // Verify we're taken to the previous page, which has the email question
        await applicantQuestions.validateQuestionIsOnPage(emailQuestionText)

        // Verify the file was saved
        await applicantQuestions.clickReview()
        await applicantQuestions.expectReviewPage()

        await applicantQuestions.expectQuestionAnsweredOnReviewPage(
          fileUploadQuestionText,
          'sample.pdf',
        )
      })
    })

    test.describe('continue button', () => {
      test('clicking continue without file shows error on same page', async ({
        applicantQuestions,
        applicantProgramOverview,
      }) => {
        await applicantQuestions.clickApplyProgramButton(programName)
        await applicantProgramOverview.startApplicationFromProgramOverviewPage(
          programName,
        )
        await applicantQuestions.expectQuestionOnReviewPage(emailQuestionText)

        await applicantQuestions.clickContinue()

        await applicantQuestions.expectQuestionOnReviewPage(
          fileUploadQuestionText,
        )

        // Don't upload a file, and click Continue.
        await applicantQuestions.clickContinue()

        // Verify we're still on the file upload question block and an error is shown
        await applicantQuestions.validateQuestionIsOnPage(
          fileUploadQuestionText,
        )

        await applicantQuestions.expectRequiredQuestionError(
          '.cf-question-error-message',
        )
      })

      test('clicking continue with file saves file and redirects to next page', async ({
        applicantQuestions,
        applicantProgramOverview,
      }) => {
        await applicantQuestions.clickApplyProgramButton(programName)
        await applicantProgramOverview.startApplicationFromProgramOverviewPage(
          programName,
        )

        await applicantQuestions.expectQuestionOnReviewPage(emailQuestionText)
        await applicantQuestions.clickContinue()

        await applicantQuestions.expectQuestionOnReviewPage(
          fileUploadQuestionText,
        )

        await applicantQuestions.answerFileUploadQuestion(
          'some sample text',
          'sample.pdf',
        )
        await applicantQuestions.clickContinue()

        // Verify we're taken to the next page
        await applicantQuestions.validateQuestionIsOnPage(numberQuestionText)

        // Verify the file was saved
        await applicantQuestions.clickReview()
        await applicantQuestions.expectReviewPage()
        await applicantQuestions.expectQuestionAnsweredOnReviewPage(
          fileUploadQuestionText,
          'sample.pdf',
        )
      })

      test('clicking continue without new file redirects to next page', async ({
        applicantQuestions,
      }) => {
        // First, open the email block so that the email block is considered answered
        // and we're not taken back to it when we click "Continue".
        // (see test case 'clicking continue button redirects to first unseen block').
        await applicantQuestions.applyProgram(programName)
        await applicantQuestions.clickContinue()

        // Answer the file upload question
        await applicantQuestions.answerFileUploadQuestion(
          'some old text',
          'old.pdf',
        )
        // Note: If we clicked "Save & next" here, we would be taken to the third block.
        // Clicking *any* button on that third block will save our data, which guarantees
        // that the third block will be marked as seen.
        // Since this test is actually about verifying that clicking "Continue" will
        // take us to the next unseen block, we want the third block to remain unseen.
        // So, we instead click "Review" here to save the file and go to the review page
        // without seeing the third block.
        await applicantQuestions.clickReview()

        // Re-open the file upload question
        await applicantQuestions.expectReviewPage()
        await applicantQuestions.editQuestionFromReviewPage(
          fileUploadQuestionText,
        )

        // Click "Continue"
        await applicantQuestions.clickContinue()

        // Verify we're taken to the next page
        await applicantQuestions.validateQuestionIsOnPage(numberQuestionText)

        // Verify the old file is still present
        await applicantQuestions.clickReview()
        await applicantQuestions.expectReviewPage()
        await applicantQuestions.expectQuestionAnsweredOnReviewPage(
          fileUploadQuestionText,
          'old.pdf',
        )
      })
    })
  })
})

test.describe('file upload improvements feature flag enabled', () => {
  const programName = 'File upload improvements program'
  const fileUploadQuestionText = 'Upload anything from your computer'

  test.beforeEach(async ({page, adminPrograms, seeding}) => {
    await seeding.seedQuestions()
    await loginAsAdmin(page)

    await adminPrograms.addAndPublishProgramWithQuestions(
      [SAMPLE_QUESTIONS.fileUpload],
      programName,
    )

    await logout(page)
  })

  test('selecting a file does not trigger form submission', async ({
    page,
    applicantQuestions,
  }) => {
    let urlBeforeUpload: string

    await test.step('Enable feature flag and navigate to file upload question', async () => {
      await enableFeatureFlag(page, 'FILE_UPLOAD_QUESTION_IMPROVEMENTS_ENABLED')
      await applicantQuestions.applyProgram(programName)
      urlBeforeUpload = page.url()
    })

    await test.step('Select a file and wait for htmx response', async () => {
      await applicantQuestions.answerFileUploadQuestion(
        'some file content',
        'test-file.pdf',
      )
      await waitForHtmxReady(page)
    })

    await test.step('Verify page did not navigate', async () => {
      expect(page.url()).toBe(urlBeforeUpload)
      await applicantQuestions.validateQuestionIsOnPage(fileUploadQuestionText)
    })
  })
})

test.describe('for login only program, guest cannot see file upload question (feature flag enabled)', () => {
  const programName = 'loginonly'

  test.beforeEach(async ({page, adminPrograms, seeding}) => {
    await seeding.seedQuestions()
    await enableFeatureFlag(page, 'FILE_UPLOAD_QUESTION_IMPROVEMENTS_ENABLED')

    await test.step('create a new program', async () => {
      await loginAsAdmin(page)
      await adminPrograms.addProgram(programName)

      await adminPrograms.editProgramBlockUsingSpec(programName, {
        description: 'First block',
        questions: [{name: SAMPLE_QUESTIONS.fileUpload, isOptional: false}],
      })
      await adminPrograms.goToProgramDescriptionPage(programName)
      await adminPrograms.setProgramToLoginOnly(true)
      await adminPrograms.submitProgramDetailsEdits()
      await adminPrograms.publishAllDrafts()
      await logout(page)
    })
  })

  test('guest user on landing in file upload question, only sees the alert', async ({
    page,
    applicantQuestions,
  }) => {
    let fileuploadURL: string

    await test.step('logged in user navigates to file upload question', async () => {
      await loginAsTestUser(page)
      await page.goto(`/programs/${programName}`)
      await page
        .getByRole('link', {name: 'Start an application'})
        .first()
        .click()
      // Logged in user answers the file upload question
      await applicantQuestions.answerFileUploadQuestion('test', 'new.pdf')

      fileuploadURL = page.url()
      await logout(page)
    })

    await test.step('guest user tries to navigate to file upload question', async () => {
      await page.goto(fileuploadURL)
      await expect(page.getByRole('button', {name: 'Continue'})).toBeHidden()
      await expect(
        page.getByRole('heading', {
          name: 'You must log in to apply for this program',
        }),
      ).toBeVisible()
      await expect(
        page.getByText(
          'Please log in or create an account to continue with this application.',
        ),
      ).toBeVisible()
      await expect(page.getByRole('button', {name: 'Log in'})).toBeVisible()
    })
  })
})

test.describe('file upload question with file upload improvements feature flag enabled', () => {
  const programName = 'File upload improvements program'

  test.beforeEach(async ({page, adminPrograms, seeding}) => {
    await seeding.seedQuestions()
    await enableFeatureFlag(page, 'FILE_UPLOAD_QUESTION_IMPROVEMENTS_ENABLED')
    await loginAsAdmin(page)

    await adminPrograms.addAndPublishProgramWithQuestions(
      [SAMPLE_QUESTIONS.fileUpload],
      programName,
    )
    await logout(page)
  })

  test('sees popup if navigating away before upload is complete', async ({
    applicantQuestions,
    page,
  }) => {
    await applicantQuestions.applyProgram(programName)

    // Dispatch the event artificially because the HTMX request completes
    // instantly in tests, so we need to simulate an in-flight upload to
    // have time to attempt navigation.
    await page.evaluate(() => {
      const fileInput = document.querySelector(
        '.cf-question-fileupload input[type=file]',
      ) as HTMLInputElement

      // Set a mock file so validation passes
      const dataTransfer = new DataTransfer()
      dataTransfer.items.add(
        new File(
          [
            '%PDF-1.4\n1 0 obj\n<< /Type /Catalog >>\nendobj\ntrailer\n<<>>\n%%EOF\ntest',
          ],
          'test.pdf',
          {type: 'application/pdf'},
        ),
      )
      fileInput.files = dataTransfer.files

      // Dispatch on the file input with bubbles: true to match real HTMX
      // behavior, where events are dispatched on the element and bubble up.
      // Real HTMX also passes the request's xhr in the event detail.
      fileInput.dispatchEvent(
        new CustomEvent('htmx:beforeRequest', {
          bubbles: true,
          detail: {elt: fileInput, xhr: new XMLHttpRequest()},
        }),
      )
    })

    const initialUrl = page.url()

    page.on('dialog', async (dialog) => {
      expect(dialog.type()).toBe('beforeunload')
      await dialog.dismiss()
    })

    await page
      .getByRole('link', {
        name: 'TestCity CiviForm',
      })
      .click()

    expect(page.url()).toBe(initialUrl)
  })
})
