# Please see the README.md in the same directory for more information on localization.
#
# ALWAYS add context strings to the Transifex dashboard immediately after
# merging changes to this file. See
# https://github.com/civiform/civiform/wiki/Internationalization-(i18n)#internationalization-for-application-strings

#-------------------------------------------------------------#
# GENERAL - contains text that corresponds to multiple views. #
#-------------------------------------------------------------#

# The text on the button an applicant clicks to log out of their session.
button.logout=Mag-logout
# Message displayed before the support email address in the page footer for applicants.
footer.supportLinkDescription=Para sa suporta na pang teknikal, tawagan
# Text in the footer telling users that this is an official website of the specified Civic entity.
footer.officialWebsiteOf=Opisyal na website ng {0}
# Text on a link that will scroll to the top of the page
footer.returnToTop=Bumalik sa itaas
# A message in the footer directing users to technical support. The placeholder is a link to
# send an email to CiviForm technical support.
footer.technicalSupport=Para sa technical support: {0}
# A message in the footer directing users to technical support. The placeholder is an email.
footer.technicalSupport.v2=Para sa technical support: Mag-email sa {0}
# Placeholder message when an applicant clicked the "Continue as Guest".
# This should be consistent with button.guestLogin.
guest=Bisita
# Clicking this button shows a dropdown menu to change the display language
button.languages=Pumili ng Wika
# Label read by screen readers for the language dropdown shown in the page header.
label.languageSr=Pumili ng wika
# A label on the button that opens the header menu shown on mobile
header.menu=Menu
# Message for guest users to end their session. Technically this logs out the user from the guest profile, but we use different phrasing in order to not imply that they are currently logged in from a product perspective.
header.endSession=Tapusin ang session
# Message for screen readers as part of aria label to let user know about an informational alert.
heading.informationAriaLabelPrefix=Para sa iyong impormasyon: {0}
# Message for screen readers as part of the aria label to let user know they completed an action successfully.
heading.successAriaLabelPrefix=Tagumpay: {0}
# Hidden text read by screen readers before a warning message, so users know the message is a warning.
heading.warningPrefix=Babala:
# Toast message that tells the user their session has ended, to help indicate that they are no longer logged in to an account (but still as a guest).
toast.sessionEnded=Natapos na ang iyong session.
# Message for guest users, to avoid showing "Logged in as Guest" when they are really not logged in.
header.guestIndicator=Bisitang user ka
# Message with user's name to show who you are logged in as.
header.userName=Nakalog-in bilang {0}
# Error message to answer a required question
validation.isRequired=Ang tanong na ito ay kinakailangan.
# Error message to fill a required field
validation.fieldIsRequired=Ang field na ito ay kinakailangan.
# Validation error that is shown when the user input couldn't be converted for any reason.
validation.invalidInput=Maaari lamang ay maglagay ng halaga para sa bawat linya.
content.requiredFieldsNote=Tandaan: Nire-require ang mga field na may markang {0}.
# Disclaimer at top of form explaining that asterisks mark required questions. The placeholder is the red, bold asterisk used throughout the page.
content.requiredFieldsNoteNorthStar=Minamarkahan ng asterisk ({0}) ang mga nire-require na field.
content.optional=(opsyonal)
toast.errorMessageOutline=Error: {0}
# Description for an "X" button that will close a dialog, modal, or page.
button.close=Isara
# Button text that will navigate the applicant to a page where they can review previous answers
button.review=Pagsusuri
# Button text that will go back to the previous page.
button.goBack=Bumalik
# Indicator for screen readers that a link will open in a new tab. Meant to be used with aria label text eg. "Program details, opens in a new tab"
link.opensNewTabSr=magbubukas sa bagong tab
# Aria-label for the primary navigation
label.primaryNavigation=Pangunahing navigation
# Aria-label for agency identifier
label.agencyIdentifier=Identifier ng ahensya,
# Aria-label for guest session alert
label.guestSessionAlert=Alerto ng impormasyon ng session ng bisita

# Link to skip to the main content of the page
link.skipToMainContent=Lumaktaw sa pangunahing content

#-------------------------------------------------------------#
# LOGIN - contains text that for login page.                  #
#-------------------------------------------------------------#

# The text on the button an applicant clicks to create an account.
button.createAnAccount=Gumawa ng account
# The text on the button in the login drop down an applicant clicks to log in to their session.
button.applicantLogin=Log in ng aplikante
# The text on the button in the login drop down an admin clicks to log in to their session.
button.adminLogin=Log in ng Administrator
# The text on the button an applicant clicks to log in to their session.
button.login=Maglog-in
# The text on the button an applicant clicks to sign in to their session.
button.signIn=Mag-sign in
# The text between creating a new account, and becoming a guest
content.or=o
# The text on the button for applicants to create a new account.
button.createAccount=Gumawa ng account
# Asking whether the user is an administrator for the program
content.adminFooterPrompt=Isa ka bang administrator?
# The text on the anchor for admins to log in to their session.
link.adminLogin=Admin login

#--------------------------------------------------------------------------#
# PROGRAM FORM - contains text shown when filling out an application form. #
#--------------------------------------------------------------------------#

# Hint placed above file input for questions which accept a single file.
input.singleFileUploadHint=Pumili ng file
# Hint placed above file input for questions which accept multiple, but not unlimited, files. {0} contains a number,
# 2 or greater, representing the maximum number of files.
input.multipleFileUploadHint=Pumili ng isa o higit pang file (maximum na {0})
# Hint placed above file inputs which accept any number of files.
input.unlimitedFileUploadHint=Pumili ng isa o higit pang file
# Hint placed above a file input, after the hint about how many files can be selected, giving the largest size each
# file can be. {0} contains a number representing the maximum file size in megabytes, for example 100.
input.fileUploadMaxSizeHint=Each file must be less than {0} MB.
# Hint placed above a file input, after the hint about the largest file size, listing the file types that can be
# uploaded. {0} contains a comma-separated list of file type names, for example "JPEG, PNG, PDF".
input.fileUploadAcceptedTypesHint=This question accepts {0} file types.
# Screen reader text for the file input when exactly 1 file has already been uploaded.
# Screen readers announce this when focusing the input, instead of the browser-native "No file selected" text.
input.filesAlreadyUploadedAriaLabel.singular=1 file ang nai-upload na. Pumili ng file upang mag-upload pa.
# Screen reader text for the file input when 2 or more files have already been uploaded. {0} is the number of files.
# Screen readers announce this when focusing the input, instead of the browser-native "No file selected" text.
input.filesAlreadyUploadedAriaLabel.plural={0} (na) file ang nai-upload na. Pumili ng file upang mag-upload pa.
# The button text for saving the current applicant-entered data and continuing to the next screen in the form.
button.nextScreen=Susunod
# The button text for navigating to the previous screen in the form.
button.previousScreen=Nakaraang
# The label on a button that will navigate the user to the previous section of the form.
button.back=Bumalik
# The label on a button that will save user answers and navigate to the summary of the application.
button.reviewAndExit=Suriin at isumite
# The current screen the user is on ({0}) out of the number of total screens in the application.
content.blockProgress={0} sa {1}
# An aria-label on a progress bar showing user how much of the application they have completed.
content.blockProgressLabel=Pag-usad ng aplikasyon
# Heading on the application review page. The page shows all the answers the user inputted.
heading.reviewAndSubmit=Suriin at isumite
# A toast message that displays when a program is not fully localized to the applicant's preferred locale.
toast.localeNotSupported=Pasensya na, hindi ganap na nakasalin ang program na ito sa iyong mas gustong wika.
# A link that appears next to the create account button that offers applicants the option to not create an account right now.
link.applyToAnotherProgram=Mag-aplay sa ibang programa
# Displayed in breadcrumbs to link back to the main entry point of the applicant's portal. In effect a shortening of "Homepage".
link.home=Home
# Displayed in breadcrumbs to indicate this is an application of the supplied program name.
link.applicationForProgram=Application para sa {0}
# Anchor which when clicked removes a file the user has previously uploaded.
link.removeFile=Alisin ang file
# Screen reader text for a link which when clicked removes a file the user has previously uploaded. {0} is the file name.
link.removeFileSr=Alisin ang file na {0}
# Title of a pop-up informing the user that there were errors in the information they inputted. (new version for North Star)
modal.errorSaving.title=Kailangang ayusin ang ilang sagot sa page na ito
# Text of a pop-up informing the user that continuing to the review page will lose the information inputted since it has errors unless they are corrected. (new version for North Star)
modal.errorSaving.content.review=May ilang error o ilang field na naiwang blangko sa page na ito sa iyong aplikasyon. Kung magpapatuloy ka sa page ng pagsusuri, hindi mase-save ang anumang impormasyong inilagay sa page na ito hanggang sa ayusin ang mga error.
# Text of a pop-up informing the user that continuing to the previous page will lose the information inputted since it has errors unless they are corrected. (new version for North Star)
modal.errorSaving.content.previous=May ilang error o ilang field na naiwang blangko sa page na ito sa iyong aplikasyon. Kung magpapatuloy ka sa nakaraang page, hindi mase-save ang anumang impormasyong inilagay sa page na ito hanggang sa ayusin ang mga error.
# Text of button that discards all the information the user has inputted and navigates to the application review page. (new version for North Star)
modal.errorSaving.continueButton.review=Pumunta sa page ng pagsusuri nang hindi nagse-save
# Text of button that discards all the information the user has inputted and navigates to the application preview page. (new version for North Star)
modal.errorSaving.continueButton.previous=Pumunta sa nakaraang page nang hindi nagse-save
# Text of button that shows the previous inputted information and asks to fix the errors with it. (new version for North Star)
modal.errorSaving.fixButton=Manatili rito at ayusin ang iyong mga sagot

#----------------------------------------------------------------------------#
# APPLICANT HOME PAGE - contains text specific to the applicant's home page. #
#----------------------------------------------------------------------------#

# The text on the button an applicant clicks to apply to a specific program.
button.apply=Mag-aplay
# The text on the button an applicant clicks to edit the application for a specific program.
button.edit=I-edit
button.startSurvey=Simulan ang survey
# The text on a button to view and apply to a program. Clicking the button leads to the program overview page.
button.viewAndApply=Tingnan at mag-apply
# The screen reader text on a button to view and apply to a program. The variable represents the program name.
button.viewAndApplySr=Tingnan at mag-apply sa {0}
# The text on a button to view program on a new tab. This is used for external programs.
button.viewInNewTab=Tingnan sa bagong tab
# The screen reader text on a button to view program on a new tab. The variable represents the program name. This is used for external programs.
button.viewInNewTabSr=Tingnan ang {0} sa bagong tab
# The text for the button that allows a guest to bypass the login prompt modal.
button.continueToApplication=Magpatuloy sa application
# Text for applicants to understand the section is for finding programs
content.findPrograms=Maghanap ng mga program
# Main home page heading, updated to be more generic
heading.homepage.v2=Mag-apply para sa mga programa ng pamahalaan online
# Main home page intro text
content.homepageIntro=Para makakuha ng tulong sa pagkain, transportasyon, pangangalaga sa bata, utility, at higit pa, i-click ang isa sa mga opsyon sa ibaba. Puwede kang mag-apply sa isang programa sa bawat pagkakataon.
# Main home page intro text, updated to be more generic
content.homepageIntro.v2=Tuklasin ang mga serbisyo kung saan posibleng kwalipikado ka. Ginagamit ulit ng CiviForm ang iyong impormasyon para matulungan kang mas mabilis na makuha ang mga ito.
# The label for the program filter buttons
label.programFilters=Mga filter ng programa
# The label for the program filter checkboxes
label.programFilters.v2=Sa aling bagay mo gustong makakuha ng tulong?
# The button to apply program filters
button.applySelections=I-apply ang mga napili
# The button to clear program filter selections
button.clearSelections=I-clear ang mga napili
# Link text to read more about a program.
link.programDetails=Mga detalya ng programa
# The same text, read for screen readers.
link.programDetailsSr=Mga detalye ng programa para sa {0}, bubukas sa bagong tab
# The title of the page for the list of programs.
title.programs=Mga programa at mga serbisyo
# The title for the section in the list of programs that contains the pre-screener form and should be started first.
title.getStartedSection=Magsimula
# Title of the section on the home page that shows programs for which the applicant has already started or submitted applications.
title.myApplicationsSection=Mga aplikasyon ko ({0})
# Title of the section on the home page that shows programs for which the applicant has already started or submitted applications.
title.myApplicationsSection.v2=Mga aplikasyon ko
# Title of the section on the home page that shows any programs that don't match the selected filters, with the number of programs in parentheses.
title.otherProgramsSection.v2=Iba pang programa at serbisyo ({0})
# Title of the section on the home page that shows all programs when no filter is selected, with the number of programs in parentheses.
title.programsSection.v2=Mga programa at serbisyo ({0})
# Title of the section on the home page that shows any available programs that have not yet been applied to.
title.availableProgramsSection=Mga programa at serbisyo
# Title of the section on the home page that shows programs that match any of the selected filters.
title.recommendedSection.v2=Mga programa batay sa mga pinili mo ({0})
# Informational tag on an in-progress application card
label.inProgress=Hindi pa naisumite
# Informational tag on a submitted application card. Used when the date of submission is unknown.
label.submitted=Naisumite
# Informational tag on a submitted application card. The parameter is the date of the submission.
label.submittedOn=Naisumite noong {0}
# Informational tag on a submitted application card. The first paramater is the status applied to an application. The second parameter is the date the status was applied.
label.statusOn={0} noong {1}
# Title of the external program modal that opens when a user clicks on an external program card.
title.externalProgramModal=Magbubukas ito ng ibang website
# Content of the external program modal that opens when a user clicks on an external program card.
content.externalProgramModal=Para pumunta sa website ng programa kung saan makakakuha ka ng higit pang detalye at makakapag-apply ka, i-click ang Magpatuloy

#------------------------------------------------------------------------------------------------------#
# TRUSTED INTERMEDIARY DASHBOARD PAGE - text when adding, editing, deleting, or searching for a client #
#------------------------------------------------------------------------------------------------------#

# Message when information about a client, like their name or contact information is updated.
banner.clientInfoUpdated=Matagumpay na na-update ang impormasyon ng kliyente.
# Message when a user successfully creates a client account.
banner.newClientCreated=Matagumpay na nakagawa ng bagong kliyente.
# Banner at the top of the page with the name of the client substituted in when viewing an application.
banner.viewApplication=Nag-a-apply ka para sa {0}. Sinusubukan mo bang mag-apply para sa ibang kliyente?


# Button that allows a user to add a client to the CiviForm system.
button.addNewClient=Magdagdag ng bagong kliyente
# Button that brings the user back to the list of their clients.
button.backToClientList=Bumalik sa listahan ng kliyente
# Button that allows the user to cancel the progress they make on adding or editing a client.
button.cancel=Kanselahin
# Button that allows the user to clear any search parameters they have already entered.
button.clearSearch=I-clear ang paghahanap
# Button to navigate to the next page.
button.nextPage=Susunod
# Button to save information that has been entered.
button.save=I-save
# Button to execute a search to filter a client list.
button.search=Maghanap
# Button to start an application on behalf of a client.
button.startApp=Magsimula ng application
# Button to redirect to the login page when the applicant is not logged in for login-only programs.
button.startAppForLoginOnlyProgram=Mag-sign in upang simulan ang isang aplikasyon
# Button to view the applications belonging to an applicant.
button.viewApplications=Tingnan ang mga application
# Button to view and add clients
button.viewAndAddClients=Tumingin at magdagdag ng mga kliyente

# Part of the confirmation banner which appears after a new client has been added to a community-based organization.
content.clientCreated=Naidagdag na sa listahan ng kliyente mo ang iyong bagong kliyenteng si {0}. Puwede ka nang magsimulang magsumite ng mga application para sa kliyenteng ito.
# The tooltip of the email input field.
content.emailTooltip=Magdagdag ng email address para awtomatikong makatanggap ang iyong kliyente ng mga update sa status kaugnay ng kanyang aplikasyon. Kapag walang email, ikaw o ang iyong organisasyong nakabatay sa komunidad ang responsable sa pagbibigay-alam ng mga update sa iyong kliyente.
# For each client on the client list, shows the number of applications that have been submitted for them.
content.numberOfAppSubmitted={0} (na) application ang naisumite
# Shows that a single application has been submitted on behalf of the client.
content.oneAppSubmitted=1 aplikasyon ang naisumite

# Header for the page with the Organization Members table.
header.acctSettings=Mga setting ng account
# Tab label for getting to the client list page
header.clientList=Listahan ng kliyente
# Label for search
header.search=Search

# A column header in the Organization Members table. Entries may be "Not yet logged in" or "Last submitted application on MM-DD-YYYY".
label.acctStatus=Status ng account
# Label above the phone number for each client on the client list.
label.contactInfo=Impormasyon sa Pakikipag-ugnayan
# The label above the input field for the day of the client birth date. i.e. 12 for November 12
label.day=Araw
# Label above the birth date input field when creating or editing a client
label.dob=Petsa ng kapanganakan
# Example above the 3 birth date input fields (Month, Day, Year).
label.dobExample=Halimbawa: Enero 28, 1986
# Visible format instructions above applicant memorable date Month/Day/Year fields. Hidden from screen readers; each field has its own screen-reader-only hint.
hint.memorableDate=Select a month. Enter 1-31 for the day and a 4 digit year e.g. 1996.
# Screen-reader-only format instruction for the Month dropdown of a memorable date.
hint.memorableDate.month=Select a month from the dropdown.
# Screen-reader-only format instruction for the Day text input of a memorable date.
hint.memorableDate.day=Enter 1-31.
# Screen-reader-only format instruction for the Year text input of a memorable date.
hint.memorableDate.year=Enter a 4 digit year e.g. 1996.
# Label above the "Email" column of the community-based organization members table.
label.email=Email
# Validation error message below date of birth input when the TI clicks on save without filling out the field.
label.errorDOB=Kinakailangan ang petsa ng kapanganakan
# Validation error message below first name input when the TI clicks on save without filling out the field.
label.errorFirstName=Kinakailangan ang pangalan
# Validation error message below last name input when the TI clicks on save without filling out the field.
label.errorLastName=Kinakailangan ang apelyido
# Validation error message below email input when the TI tries to create a client with an email that is already in use.
label.errorEmailInUseForClientCreate=Ginagamit na ang email address. Hindi puwedeng gawin ang aplikante kung mayroon nang account.
# Validation error message below email input when the TI tries to edit a client with an email that is already in use.
label.errorEmailInUseForClientEdit=Ginagamit na ang email address. Hindi puwedeng i-update ang aplikante kung mayroon nang account.
# Validation error shown when a TI enters an email that is not a valid email address format.
validation.invalidEmailAddress=Please enter a valid email address
# The label above the dropdown select field for the month of the client birth date.
label.month=Buwan
# Label above the "Name" column of the community-based organization members table. Each entry will be listed as "Last name, First name".
label.name=Pangalan
# Example above the name input field for the client search.
label.nameExample=Halimbawa: Gu o Darren o Darren Gu
# Label above the text input field for notes about a client.
label.notes=Mga Tala
# Label above the phone number input field when creating or editing a client.
label.phoneNum=Numero ng telepono
# The label above the Date of Birth search input for the client search.
label.searchByDob=Maghanap ayon sa petsa ng kapanganakan
# The label above the name search field of the client search.
label.searchByName=Maghanap ayon sa (mga) pangalan
# The label above the input field for the year of the client birth date.
label.year=Taon

# Link to change the client that the trusted intermediary is applying for.
link.selectNewClient=Pumili ng bagong kliyente

# This is the header above the list of clients and the client search.
title.allClients=Lahat ng kliyente
# This is the heading above a new client creation form.
title.createClient=Gumawa ng bagong kliyente
# This is the heading above the client editing form.
title.editClient=I-edit ang impormasyon ng kliyente
# This is the heading above a filtered list of clients when the filter has narrowed the search down to a certain number of clients.
title.displayingMultiClients=Nagpapakita ng {0} (na) kliyente
# This is the heading above a filtered list of clients when the filter has narrowed the search down to a single client.
title.displayingOneClient=Nagpapakita ng 1 kliyente
# This is the heading above an unfiltered list of clients.
title.displayingAllClients=Ipinapakita ang lahat ng kliyente
# This is the heading above a table that contains the members of the current community-based organization.
title.orgMembers=Mga miyembro ng organisasyon
# HTML document title for the trusted intermediary dashboard page
title.tiDashboard=Pinagkakatiwalaang Intermediary - Pamahalaan ang Mga Kliyente - CiviForm
# HTML document title for the trusted intermediary account settings page
title.tiAccountSettings=Pinagkakatiwalaang Intermediary - Tingnan ang Mga Setting ng Account - CiviForm

#------------------------------------------------------------------------------#
#  TRUSTED INTERMEDIARY NAVIGATION AND ACCOUNT SETTINGS                        #
#------------------------------------------------------------------------------#

# Screen reader label of the client list and account settings links on the trusted intermediary dashboard.
tiAccount.nav.ariaLabel=Trusted Intermediary
# Shown instead of the email address of an organization member who does not have one.
tiAccount.noEmailAddress=(no email address)
# Status of an organization member who has signed in.
tiAccount.signedIn=OK
# Status of an organization member who has never signed in.
tiAccount.notSignedIn=Not yet signed in.

#------------------------------------------------------------------------------#
#  ADMIN TRUSTED INTERMEDIARY GROUPS                                           #
#------------------------------------------------------------------------------#

# Heading above the form for creating a trusted intermediary group, an organization that applies on behalf of clients.
adminTiGroups.create.heading=Create new trusted intermediary
# Label of the field for the name of a trusted intermediary group.
adminTiGroups.create.name=Name
# Label of the field for the description of a trusted intermediary group.
adminTiGroups.create.description=Description
# Button that creates a trusted intermediary group.
adminTiGroups.create.submit=Create
# Heading above the list of trusted intermediary groups.
adminTiGroups.list.heading=Existing trusted intermediaries
# Column header for the name and description of a trusted intermediary group.
adminTiGroups.list.nameAndDescription=Name / Description
# Column header for the number of members and clients a trusted intermediary group has.
adminTiGroups.list.size=Size
# Column header for the buttons that edit or delete a trusted intermediary group.
adminTiGroups.list.actions=Actions
# Button that opens the members of a trusted intermediary group.
adminTiGroups.list.editMembers=Edit members
# Button that deletes a trusted intermediary group.
adminTiGroups.list.delete=Delete
# Label of the selector that changes the order of the trusted intermediary groups.
adminTiGroups.list.sortBy=Sort by:
# Number of members in a trusted intermediary group. {0} is a number.
adminTiGroups.list.members=Members: {0}
# Number of clients a trusted intermediary group has. {0} is a number.
adminTiGroups.list.clients=Clients: {0}
# Placeholder of the selector that changes the order of the trusted intermediary groups.
adminTiGroups.list.selectSort=-- Select sort --
# Button that applies the selected order.
adminTiGroups.list.sort=Sort

#------------------------------------------------------------------------------#
#  ADMIN TRUSTED INTERMEDIARY GROUP MEMBERS                                    #
#------------------------------------------------------------------------------#

# Link back to the list of trusted intermediary groups.
adminTiGroupMembers.back=Back to all intermediaries
# Label of the field for the email address of a member to add to the group.
adminTiGroupMembers.emailAddress=Member email address
# Button that adds a member to the group.
adminTiGroupMembers.add=Add
# Column header for the name and email address of a group member.
adminTiGroupMembers.members=Members
# Column header for whether a group member has signed in.
adminTiGroupMembers.status=Status
# Column header for the button that removes a group member.
adminTiGroupMembers.actions=Actions
# Status of a group member who has signed in.
adminTiGroupMembers.signedIn=OK
# Status of a group member who has never signed in.
adminTiGroupMembers.notSignedIn=Not yet signed in.
# Button that removes a member from the group.
adminTiGroupMembers.delete=Delete
# Column header and stacked-table label for the member name and email column on the trusted intermediary group members page.
adminTiGroupMembers.nameAndEmail=Name / Email

#------------------------------------------------------------------------#
# APPLICANT APPLICATION REVIEW PAGE - text when reviewing an application #
#------------------------------------------------------------------------#

# Submit application button
button.submit=Isumite
# Submit application button
button.submitApplication=Isumite ang application
# Continue application button
button.continue=Magsimula dito
# Button text on a button that will allow the user to start filling out a section of questions.
button.start=Magsimula
# A toast message shown after submitting an application when it's been determined the application is incomplete typically due to external changes.
toast.applicationOutOfDate=Nagkaroon ng update sa application, pakisuri at sagutan ang mga sagot para magpatuloy

# Text shown next to a question indicating that due to it, the application does not qualify or is not eligible.
content.doesNotQualify=Hindi kwalipikado
# The text that appears next to an answered question that the applicant can click on to modify the response.
link.edit=I-edit
link.answer=Sagot
# The text that appears next to a question that was answered in another program to let the user know the date it was previously answered on.
content.previouslyAnsweredOn=Sinagutan noong {0}
# An aria-label for screen readers that helps provide context for the associated edit link. The edit link is for a specific
# question, so this might say "Answer What is your name?". The {0} variable is the question text.
ariaLabel.answer=Sagot {0}

# An aria-label for screen readers that helps provide context for the associated edit link. The edit link is for a specific
# question, so this might say "Edit What is your name?". The {0} variable is the question text.
ariaLabel.edit=I-edit {0}
# Title for the summary of the pre-screener page
title.preScreenerSummary=Buod ng pre-screener para sa mga benepisyo
# Heading content at the top of the review page, where applicants can start answering questions.
title.getStarted=Magsimula na tayo
title.programSummary=Buod ng application para sa programa

#----------------------------------------------------------------------------#
# PROGRAM OVERVIEW PAGE - contains text specific to the program overview page. #
#----------------------------------------------------------------------------#

# The HTML page title for the program overview page.  The {0} is the program name.
title.programOverview={0} - Pangkalahatang-ideya sa Programa
# Heading for the section of the program overview page that contains the application steps.
heading.applicationSteps=Paano mag-apply
# Heading for the section of the program overview page where the applicant can start the application.
heading.startApplication=Simulan ang aplikasyon
# Prompt text in the start application card encouraging guests to log in to save their progress.
content.startApplicationPrompt=Handa nang mag-apply? Mag-log in upang i-save ang iyong pagsulong.
# Button text to start an application when the applicant has not started one yet.
button.startApplication=Simulan ang aplikasyon
# Button text to continue an application when the applicant has already started or submitted one.
button.continueApplication=Ipagpatuloy ang aplikasyon
# Button text in the start application section and create account alert that takes users to log in before starting an application.
button.loginToStartApplication=Mag-log in upang simulan ang aplikasyon
# Description text in the create account alert on the program overview page explaining how an account helps the user.
alert.createAccountDescriptionOverview=Gumamit ng account upang mag-log in muli para tingnan ang katayuan ng iyong aplikasyon at makatipid ng oras sa pag-a-apply sa iba pang mga programa.
# Top-level heading for the program overview page.  The {0} is the program name.
heading.programOverview=Mag-apply sa programang {0}
# The text on the button that takes users to the account creation form.
link.createAccountFromOverview=Simulan ang pag-apply nang gumagamit ng account
# The link that directs users to the start of the application without creating an account.
link.startAsGuest=Simulan ang pag-apply bilang bisita

#------------------------------------------------------------------------#
# APPLICANT ELIGIBILITY - text related to applicant eligibility #
#------------------------------------------------------------------------#

# Tab title for ineligible page
title.ineligible=Hindi kwalipikado para sa program
# Section heading
heading.eligibilityCriteria=Higit pa tungkol sa mga requirement sa pagiging kwalipikado
# Text shown that allows the users to click on a program details link to find out more about the eligibility criteria for the program.
content.eligibilityCriteria=Para sa mga pamantayan sa pagiging kwalipikado, sumangguni sa {0}
content.eligibilityCriteria.v3=Para matuto pa tungkol sa mga panuntunan sa pagiging kwalipikado ng programang ito o para direktang makipag-ugnayan sa team ng programa, basahin ang {0} (bubukas sa bagong tab).
# Text shown to explain what the user can do since they are not eligible for the program with their current answers.
content.changeAnswersForEligibility=Puwede kang bumalik sa nakaraang page para i-edit ang iyong mga sagot. O mag-apply sa isa pang programa.
# Text shown on a webpage when the applicant is ineligible for a program.
content.changeAnswersForEligibility.v2=Kung sa tingin mo ay may mali, puwede kang bumalik sa nakaraang page para i-edit ang iyong mga sagot. Puwede ka ring bumalik sa homepage para mag-apply sa ibang programa.
# Button for the applicant to go back and edit their responses.
button.goBackAndEdit=Bumalik at i-edit
# Clicking this button returns the user to the program summary page, where they can edit their responses.
button.editMyResponses=I-edit ang mga sagot ko
# Tag on the top of a program card, that lets the applicant know they may qualify for the program, based on their responses in other programs.
tag.mayQualify=Posibleng kwalipikado ka
# Tag on the top of a program card, that lets the person know their client may qualify for the program, based on their responses in other programs. This is in the case when someone is filling out applications on their client''s behalf.
tag.mayQualifyTi=Posibleng kwalipikado ang iyong kliyente
# Tag on the top of a program card, that lets the applicant know they are likely not eligible for the program, based on their responses in other programs.
tag.mayNotQualify=Posibleng hindi ka kwalipikado
# Tag on the top of a program card, that lets the person know their client is likely not eligible for the program, based on their responses in other programs. This is in the case when someone is filling out applications on their client''s behalf.
tag.mayNotQualifyTi=Posibleng hindi kwalipikado ang iyong kliyente

# Error when there was an exception while submitting the application
banner.errorSavingApplication=Nagka-error sa pag-save ng application

# Alert title when applicant may be eligible for a program
alert.eligibility_applicant_eligible_title=Posibleng kwalipikado ka para sa programang ito
# Alert text when applicant may be eligible for a program
alert.eligibility_applicant_eligible_text=Batay sa mga sagot mo, malamang na kwalipikado ka para sa programang ito.

# Alert title when applicant may not be eligible for a program
alert.eligibility_applicant_not_eligible_title=Posibleng hindi ka kwalipikado para sa programang ito.
# Alert text when applicant may not be eligible for a program
alert.eligibility_applicant_not_eligible_text=Batay sa mga sagot mo, posibleng hindi ka kwalipikado para sa programang ito. Kung nagbago ang iyong impormasyon, puwede mong i-edit ang sagot mo at ipagpatuloy ang pag-apply.
# Alert text when applicant may not be eligible for a program (new version for North Star)
alert.eligibilityApplicantNotEligibleTextShort=Batay sa iyong mga sagot sa mga sumusunod na tanong, posibleng hindi ka kwalipikado para sa programang ito.

# Alert title when applicant may be eligible for a program after the application gets updated to using a newer program version
alert.eligibility_applicant_fastforwarded_eligible_title=Posibleng kwalipikado ka para sa programang ito
# Alert text when applicant may be eligible for a program after the application gets updated to using a newer program version
alert.eligibility_applicant_fastforwarded_eligible_text=Posibleng may mga bago o na-update na tanong na nakakaapekto sa mga sagot o pagiging kwalipikado mo. Pakisuri ang lahat ng tanong sa ibaba.

# Alert title when applicant may not be eligible for a program after the application gets updated to using a newer program version
alert.eligibility_applicant_fastforwarded_not_eligible_title=Posibleng hindi ka na kwalipikado para sa programang ito
# Alert text when applicant may not be eligible for a program after the application gets updated to using a newer program version
alert.eligibility_applicant_fastforwarded_not_eligible_text=Posibleng may mga bago o na-update na tanong na nakakaapekto sa mga sagot o pagiging kwalipikado mo. Pakisuri ang lahat ng tanong sa ibaba.

# Alert title when TI client may be eligible for a program
alert.eligibility_ti_eligible_title=Posibleng kwalipikado ang kliyente mo para sa programang ito
# Alert text when TI client may be eligible for a program
alert.eligibility_ti_eligible_text=Batay sa mga sagot mo, malamang na kwalipikado ang iyong kliyente para sa programang ito.

# Alert title when TI client may not be eligible for a program
alert.eligibility_ti_not_eligible_title=Posibleng hindi kwalipikado ang kliyente mo para sa programang ito
# Alert text when TI client may not be eligible for a program
alert.eligibility_ti_not_eligible_text=Batay sa mga sagot mo, posibleng hindi kwalipikado ang iyong kliyente para sa programang ito. Kung nagbago ang impormasyon ng iyong kliyente, puwede mong i-edit ang sagot mo at ipagpatuloy ang pag-apply.
# Alert text when TI client may not be eligible for a program (new version for North Star)
alert.eligibilityTiNotEligibleTextShort=Batay sa iyong mga sagot sa mga sumusunod na tanong, posibleng hindi kwalipikado para sa programang ito ang iyong kliyente.

# Alert title when TI client may be eligible for a program after the application gets updated to using a newer program version
alert.eligibility_ti_fastforwarded_eligible_title=Posibleng kwalipikado ang kliyente mo para sa programang ito
# Alert text when TI client may be eligible for a program after the application gets updated to using a newer program version
alert.eligibility_ti_fastforwarded_eligible_text=Posibleng may mga bago o na-update na tanong na nakakaapekto sa mga sagot o pagiging kwalipikado ng kliyente mo. Pakisuri ang lahat ng tanong sa ibaba.

# Alert title when TI client may not be eligible for a program after the application gets updated to using a newer program version
alert.eligibility_ti_fastforwarded_not_eligible_title=Posibleng hindi na kwalipikado ang kliyente mo para sa programang ito
# Alert text when TI client may not be eligible for a program after the application gets updated to using a newer program version
alert.eligibility_ti_fastforwarded_not_eligible_text=Posibleng may mga bago o na-update na tanong na nakakaapekto sa mga sagot o pagiging kwalipikado ng kliyente mo. Pakisuri ang lahat ng tanong sa ibaba.

# Alert on the program overview page letting the user know that they will likely be eligible for the program.
alert.likelyEligible=Malamang na kwalipikado ka sa programang ito batay sa mga sagot sa ibang pag-apply.
# Alert on the program overview page letting the user know that they will likely NOT be eligible for the program.
alert.likelyIneligible=Posibleng hindi ka maging kwalipikado para sa programang ito batay sa mga sagot sa ibang pag-apply.
# Alert on the program overview page letting a trusted intermediary know that their client will likely be eligible for the program.
alert.clientLikelyEligible=Malamang na kwalipikado ang kliyente mo sa programang ito batay sa mga sagot sa ibang pag-apply.
# Alert on the program overview page letting a trusted intermediary know that their client will likely NOT be eligible for the program.
alert.clientLikelyIneligible=Posibleng hindi maging kwalipikado ang kliyente mo para sa programang ito batay sa mga sagot sa ibang pag-apply.

#---------------------------------------------------------------------------------------------#
# APPLICANT APPLICATION CONFIRMATION PAGE - text for a page confirming application submission #
#---------------------------------------------------------------------------------------------#

# Title on the page after the applicant has successfully submitted an application.
title.applicationConfirmation=Pagkumpirma ng aplikasyon
# A confirmation message that shows after an applicant has submitted their application.
content.confirmed=Salamat sa pag-aplay sa {0}.  Ang inyong aplikasyon ay natanggap na, at ang ID ng application ninyo ay {1}.
# Title (not a main page title) on section prompting an applicant to create an account or sign in to save their data.
title.createAnAccount=Gumawa ng account o magsign-in
# The title of a pop-up informing an applicant to sign in before continuing with the application
title.signInModal=Mag-sign in gamit ang account
# The text of a pop-up informing an applicant to sign in so they can access the application later before continuing with the application
content.signInModal=Magagawa mong tingnan ang status ng isang aplikasyon, gumawa ng mga pagbabago rito, at mabilis na mag-apply sa ibang programa kapag gumawa ka ng account.

# A message to show on the login prompt modal that encourages users to log in before applying to a program from the programs index page.
content.initialLoginModalPrompt=Bago ka magpatuloy, mag-log in sa iyong {0} account o gumawa ng account. Makakapag-apply ka para sa maraming programa nang hindi kinakailangang ilagay ulit ang parehong impormasyon. Puwede ka ring mag-edit ng mga aplikasyon at tumingin ng mga status ng iyong aplikasyon.
# A button for continuing to apply to other programs without an account.
button.continueWithoutAnAccount=Magpatuloy nang walang account
title.preScreenerConfirmation=Mga programa kung saan puwede kang maging kwalipikado
# Title on the page after a trusted intermediary has successfully filled out the pre-screener form.
title.preScreenerConfirmationTi=Mga programa kung saan puwedeng maging kwalipikado ang kliyente mo
# A message explaining that the applicant may be eligible for the following list of programs, and that they need to apply to them.
content.preScreenerConfirmation=Posibleng makapag-enroll ka sa mga programang ito kung mag-a-apply ka sa pamamagitan ng online na aplikasyon sa pamamagitan ng pag-click sa "Mag-apply sa mga programa."
# A message explaining that the applicant may be eligible for the following list of programs.
content.preScreenerConfirmation.v2=Batay sa iyong mga sagot, posibleng kwalipikado ka sa mga sumusunod na programa:
# A message explaining that the trusted intermediary's client may be eligible for the following list of programs, and that they need to apply to them.
content.preScreenerConfirmationTi=Posibleng makapag-enroll ang kliyente mo sa mga programang ito kung mag-a-apply ka sa pamamagitan ng online na aplikasyon sa pamamagitan ng pag-click sa "Mag-apply sa mga programa."
# A message explaining that the trusted intermediary's client may be eligible for the following list of programs.
content.preScreenerConfirmationTi.v2=Batay sa iyong mga sagot, posbileng kwalipikado ang kliyente mo sa mga sumusunod na programa:
# A message explaining that there were no programs the applicant is currently eligible for. The {0} parameter is a link to another website, where the text is the name of that site. It may read "Access Arkansas", for example.
content.preScreenerNoMatchingPrograms=Hindi makahanap ang pre-screener ng mga programa kung saan puwede kang maging kwalipikado sa panahong ito. Pero puwede kang mag-apply sa mga programa anumang oras sa pamamagitan ng pag-click sa "Mag-apply sa mga programa." O para tumingin ng mga karagdagang programa, puwede kang pumunta sa {0}
# A message explaining that there were no programs the trusted intermediary's client is currently eligible for. The {0} parameter is a link to another website, where the text is the name of that site. It may read "Access Arkansas", for example.
content.preScreenerNoMatchingProgramsTi=Hindi makahanap ang pre-screener ng mga programa kung saan puwedeng maging kwalipikado ang kliyente mo sa panahong ito. Pero puwede kang mag-apply sa mga programa anumang oras sa pamamagitan ng pag-click sa "Mag-apply sa mga programa." O para tumingin ng mga karagdagang programa, puwede kang pumunta sa {0}
# A header above a list of other programs the applicant might be interested in applying to.
content.otherProgramsToApplyFor=Ibang programang posibleng kainteresan mo
# Button on the "Application Submitted" page. Clicking it downloads the user's application.
button.downloadApplication=I-download ang iyong application
# A button prompting users to apply to programs.
button.applyToPrograms=Mag-apply sa mga programa
# Heading above a section showing the user's name, confirmation number, and date
heading.yourSubmissionInformation=Ang mga detalye ng iyong aplikasyon
# Text above the name of the person who submitted this application
heading.applicantName=Sino ang nagsumite ng aplikasyong ito
# Text above the confirmation number of the application
heading.confirmationNumber=Numero ng kumpirmasyon
# Text above the date submitted of the application
heading.dateSubmitted=Petsa ng pagsusumite
# Text above a message telling the user they can print this page
heading.forYourRecords=Kumpirmasyon para sa iyong mga record
# Text above a button to print this page
content.youCanPrint=Puwede mong i-print ang kumpirmasyong ito para sa iyong mga record.
# Heading above a paragraph explaining the next steps in the application process
heading.nextSteps=Ano ang mga susunod na hakbang ko?
# Confirmation "alert" message that appears next to a checkmark icon. {0} is the program name, such as "Housing Assistance Program"
alert.submitted=Isinumite mo ang iyong aplikasyon sa {0}
#  Information "alert"  title for programs that require an account to apply
alert.createAccountForLoginOnly=Para ma-access ang aplikasyon mo sa ibang pagkakataon, dapat kang gumawa ng account
# Informational "alert" title to encourage the user to create an account
alert.createAccount=Para i-access ang iyong aplikasyon sa ibang pagkakataon, gumawa ng account
# Description text in an alert that explains how creating an account can help the user
alert.createAccountDescription=Magagawa mong tingnan ang status ng iyong aplikasyon at mabilis na mag-apply sa ibang programa kapag na-save mo ang impormasyon mo sa isang account.
# Informational alert to let the user know there are no additonal programs for them to start an application for at this time.
alert.noProgramsAvailable=Nagsimula o nagsumite ka ng application para sa lahat ng programang available sa panahong ito.
# Hyperlink to log in to an existing account
content.loginToExistingAccount=Mag-sign in sa kasalukuyang account
# Informational "alert" title to push user to login as the program is only for logged in user
alert.loginOnly=Dapat kang mag-log in para mag-apply sa programang ito
# Description text in an alert that explains why the user must log in to apply for the program
alert.loginOnlyDescription=Mangyaring mag-log in o gumawa ng account para makapagpatuloy sa aplikasyong ito.
# Informational "alert" title on the application review page for a program that is no longer open to this applicant. They can still see their answers but can't edit or submit them
alert.noLongerAcceptingApplications=This program is no longer accepting applications

#-------------------------------------------------------------------------------------------------------------------------#
# APPLICANT DUPLICATE SUBMISSION PAGE/MODAL - text for a page informing the applicant of a duplicate submission and redirecting #
#-------------------------------------------------------------------------------------------------------------------------#

title.noChangesToSave=Walang pagbabagong ise-save para sa {0}
content.noChanges=Wala ka pang ginagawang anumang pagbabago sa aplikasyon. Gusto mo bang magpatuloy sa pag-edit?
button.continueEditing=Magpatuloy sa pag-edit
button.exitApplication=Lumabas sa aplikasyon


#--------------------------------------------------------------------------------------------------------------#
# Disabled program error page - error info page when user tries to access a disabled program via its deep link #
#--------------------------------------------------------------------------------------------------------------#

# Title of the page stating the program is disabled
title.programNotAvailable=Hindi na available ang program na ito
# Info stating program disabled and see home page for other options.
content.disabledProgramInfo=Pasensya na, na-disable ang program na sinusubukan mong i-access. Para makakita ng mga karagdagang program, bumalik sa home page.
# Button text on a button that takes the user back to the home page.
button.homePage=Bumalik sa homepage

#--------------------------------------------------------------------------------------------------------------#
# ADMIN PROGRAM IMAGE - admin-facing text for uploading a program summary card image                             #
#--------------------------------------------------------------------------------------------------------------#

# Title of the admin page where a program''s summary image and alt text are set.
title.adminProgramImage=Pag-upload ng larawan
# Link text to return to program editing from the program image page.
link.adminProgramImage.back=Bumalik
# Hint under the file input about maximum upload size for a program summary image.
content.adminProgramImage.hintMaxSize=Ang pinakamalaking laki para sa pag-upload ng larawan ay 1MB.
# Hint under the file input about maximum upload size for a program summary image. {0} is the maximum size in megabytes.
content.adminProgramImage.hintMaxSize.v2=The maximum size for image upload is {0}MB.
# Hint explaining automatic 16x9 cropping and that the preview reflects saved images.
content.adminProgramImage.hintCrop=Ang larawan ay awtomatikong iko-crop sa 16x9. Ipinapakita ng preview ng card ng programa sa kanan ang naka-save na larawan.
# Label for the field where the admin enters alt text for the program summary image.
label.adminProgramImage.altText=Ilagay ang paglalarawan ng larawan (Alt Text)
# Button to leave the program image step and continue program setup (creation flow).
button.adminProgramImage.continue=Magpatuloy
# Button to save and return when editing an existing program (non-creation flow).
button.adminProgramImage.save=I-save
# Button to delete an uploaded program image
button.adminProgramImage.delete=Tanggalin ang larawan
# Message shown when alt text is required but missing.
validation.adminProgramImage.altTextRequired=Ang paglalarawan ng larawan ay kinakailangan kapag nag-upload ng isang larawan ng programa.
# Toast after saving a program image and alt text together.
toast.adminProgramImage.imageAndDescriptionSaved=Nai-save ang larawan gamit ang paglalarawan na: {0}
# Toast after saving alt text without uploading a new file.
toast.adminProgramImage.descriptionSet=Nai-set ang paglalarawan ng larawan sa {0}
# Error when alt text cannot be cleared while an image remains.
toast.adminProgramImage.descriptionNotRemovable=Ang paglalarawan ay hindi maaaring alisin dahil may larawan. Tanggalin ang larawan bago tanggalin ang paglalarawan.
# Toast after deleting a program image
toast.adminProgramImage.imageRemoved=Inalis ang larawan
# Message when the program card preview cannot be rendered.
content.adminProgramImage.cardPreviewError=Error sa pagbuo ng preview ng card

#--------------------------------------------------------------------------------------------------------------#
# ADMIN QUESTION IMAGE - admin-facing text for uploading a question image                             #
#--------------------------------------------------------------------------------------------------------------#

# Message shown when alt text is required but missing.
validation.adminQuestionImage.altTextRequired=Ang paglalarawan ng larawan ay kinakailangan kapag nag-upload ng larawang pananong.
# Error when alt text cannot be cleared while an image remains.
validation.adminQuestionImage.descriptionNotRemovable=Hindi maaaring alisin ang paglalarawan dahil may larawan. Tanggalin ang larawan bago tanggalin ang paglalarawan.
# Label for the field where the admin enters alt text for the question image.
label.adminQuestionImage.altText=Ilagay ang paglalarawan ng larawan (Alt Text)

#--------------------------------------------------------------------------------------------------------------#
# ADMIN PREDICATE EDIT - admin-facing text for editing eligibility / visibility predicates in draft programs #
#--------------------------------------------------------------------------------------------------------------#

# Navigation link to go back to editing the program screen. {0} is the screen title, such as "Your Household"
link.backToEditProgramBlock=Bumalik sa pag-edit {0}

# Long form description for configuring a visibility condition and how it can be used to show or hide a screen for applicants filling out an application form with multiple screens.
content.predicateVisibilityDescription=I-configure kung kailang ipapakita o itatago ang screen na ito para sa mga aplikante batay sa mga sagot sa mga tanong sa mga naunang screen.
# Long form description for configuring an eligibility condition and how it can be used to determine if an applicant qualifies for the program. This text is followed by a link to edit the program, the full sentence reads "You can change this in the program settings."
content.predicateEligibilityDescription=Magdagdag ng mga kondisyon sa pagiging karapat-dapat para matukoy kung kwalipikado ang isang aplikante para sa programa batay sa mga sagot sa mga tanong sa screen na ito. Haharangin ang pagsusumite ng aplikasyon ng mga aplikanteng hindi nakakatugon sa minimum na kinakailangan. Mababago mo ito sa
# Long form description for configuring an eligibility condition and how it can be used to determine if an applicant qualitifies for the program.
content.predicateEligibilityDescription.v2=Magdagdag ng mga kondisyon sa pagiging kwalipikado upang matukoy kung ang isang aplikante ay kwalipikado para sa programa batay sa mga sagot sa mga tanong sa screen na ito.
# Text informing admins that ineligible applicants will be blocked from submitting an application. This text is followed by a link to edit the program, the full sentence reads "You can change this in the program settings."
content.blockIneligibleApplicants=Ang mga aplikanteng hindi natutugunan ang mga pinakamababang kinakailangan ay haharangan sa pagsusumite ng aplikasyon. Maaari mo itong baguhin sa
# Text informing admins that ineligible applicants will still be able to submit an application. This text is followed by a link to edit the program, the full sentence reads "You can change this in the program settings."
content.allowIneligibleApplicants=Ang mga aplikante ay maaaring magsumite ng aplikasyon kahit na hindi nila natutugunan ang mga pinakamababang kinakailangan. Maaari mo itong baguhin sa
# Link to edit the program. This text is appended to the long form description for eligibility conditions. The full sentence reads "You can change this in the program settings."
link.programSettings=settings ng program

# Text that precedes select option dropdowns for a form to configure screen visibility conditions. The full sentence reads "This screen is shown if any/all conditions are true:"
content.predicateScreenIs=Ang screen ay
# Text that precedes a select option dropdown for a form to configure applicant eligibility conditions. The full sentence reads "Applicant is eligible if any/all conditions are true:"
content.predicateApplicantIsEligible=Karapat-dapat ang aplikante kung
# Text that is appended to the end of a header describing a visibility or eligibility condition and before a form to configure those conditions. The full sentence reads "This screen is shown if any/all conditions are true:"
content.predicateConditionsAreTrue=totoo ang mga kondisyon:
# Text that shows on the eligibility predicate screen when no eligibility conditions are set.
content.predicateEligibilityNullState=Ang aplikante ay palaging kwalipikado.
# Text that shows on the visibility predicate screen when no visibility conditions are set.
content.predicateVisibilityNullState=Ang screen na ito ay palaging ipinapakita.

# Text that precedes a select option dropdown for a form to configure a single condition within a visibility or eligibility predicate and before a form to configure sub-conditions. The full sentence reads "Condition is true if any/all sub-conditions are true:"
content.predicateConditionIsTrueIf=Totoo ang kondisyon kung
# Text that is appended to the end of a header describing a single condition within a visibility or eligibility predicate and before a form to configure sub-conditions. The full sentence reads "Condition is true if any/all sub-conditions are true:"
content.predicateSubconditionsAreTrue=totoo ang mga sub-kondisyon:

# Label for select option dropdown to choose a question
label.predicateQuestion=Tanong
# Label for a select option dropdown to choose a field to use within a question, such as "first name", "email", "date", etc.
label.predicateField=Field
# Label for a select option dropdown to choose a state for a logical condition, such as "is equal to", "is one of", "is later than", etc.
label.predicateState=Katayuan
# Label for an input field to enter a value or multiple values.
label.predicateValue=(Mga) value
# Placeholder text for select option dropdown
option.selectPlaceholder=- Pumili -
# Hint text for providing multiple values in a single input field
content.multipleValuesInputHint=Maglagay ng listahan ng mga comma-seperated value. Halimbawa, "item1,item2,item3".
# Text between two input fields that represent a range. For example, "between input1 and input2".
content.and=at

# Button to append form fields for configuring a new condition
button.predicateAddCondition=Magdagdag ng kondisyon
# Button to remove a condition from the form
button.predicateDeleteCondition=I-delete ang kondisyon
# Button to remove all conditions from the form
button.predicateDeleteAllConditions=Tanggalin ang lahat ng kondisyon
# Link to append form fields for configuring a new sub-condition within a condition
link.predicateAddSubcondition=Magdagdag ng sub-kondisyon
# Link to remove a sub-condition from the form
link.predicateDeleteSubcondition=I-delete ang sub-kondisyon
# Link to go back to the top of the page
link.backToTop=Bumalik sa itaas
# Button to save the visibility or eligibility predicate and return to editing the program.
button.saveAndExit=I-save at mag-exit

# Confirmation dialog shown to admin for deleting all conditions in the predicate edit view
confirm.deleteAllConditions=Sigurado ka bang gusto mong tanggalin ang lahat ng kondisyon?
# Confirmation dialog shown to admin for deleting a condition in the predicate edit view
confirm.deleteSingleCondition=Sigurado ka bang gusto mong tanggalin ang kondisyong ito?
# Confirmation dialog shown to admin for leaving predicate edit without saving.
confirm.leaveWithoutSaving=Sigurado ka bang gusto mong umalis?
# Dialog to warn admin that a deletion action cannot be undone
confirm.actionNotReversable=Ang aksyong ito ay hindi na maaaring bawiin.
# Dialog to warn admin that they have unsaved changes in the predicate edit view.
confirm.unsavedChanges=Mayroon kang hindi pa naise-save na mga pagbabago na mawawala.

# Alert shown to notify admin that a visibility condition cannot be created because there are no available questions to use.
alert.predicateNoAvailableQuestionsVisibility=Walang mga available na tanong sa mga naunang screen kung saan magtatakda ng kondisyon sa visibility para sa screen na ito.
# Alert shown to notify admin that an eligibility condition cannot be created because there are no available questions to use.
alert.predicateNoAvailableQuestionsEligibility=Walang mga available na tanong sa screen na ito kung saan magtatakda ng kondisyon sa pagiging karapat-dapat.

# Label for textarea where admins can enter a message to show to applicants who are deemed ineligible based on the eligibility conditions set.
label.predicateEligibilityMessageField=Ipakita ang mensaheng ipinapakita sa mga aplikanteng hindi kwalipikado
# Help text for a textarea input explaining that markdown is supported.
content.markdownSupported=Ang markdown ay sinusuportahan

# Error message for when the admin leaves a multi-select question blank in admin predicate edit.
validation.selectionRequired=Dapat kang pumili ng kahit isang opsyon.
# Error message for when the admin leaves a question unselected in admin predicate edit.
validation.questionRequired=Dapat kang pumili ng tanong.

#----------------------------------------------------------#
# ADDRESS QUESTION - text when viewing an address question #
#----------------------------------------------------------#

# Address question labels - these are shown as the field label before an input box.
label.addressLine2=Apartment, suite, atbp. (opsyonal)
label.city=Lungsod
label.state=Estado
label.selectState=Pumili ng Estado
label.street=Address
label.zipcode=Zip code

# Validation errors that are shown when a user enters an invalid address.
validation.streetRequired=Maaari lamang na ilagay ang wasto na pangalan ng kalye, at ang numero.
validation.cityRequired=Maaari lamang na ilagay ang Lungsod.
validation.currencyMisformatted=Ang currency ay dapat nasa isa sa mga sumusunod na format: 1000 1,000 1000.30 1,000.30
validation.currencyMisformatted.v2=Ang pera ay dapat may dalawang numerikal na karakter (0-9) pagkatapos ng sampuing tuldok. Ang pinakamahabang haba ay 19 na karakter.
validation.stateRequired=Maaari lamang na ilagay ang Estado.
validation.invalidZipcode=Maaari lamang na ilagay ang 5-bilang na ZIP code.
validation.noPoBox=Maaari lamang na ilagay ang wasto na adres. Kami ay hindi natanggap ng mga PO Box.

#-------------------------------------------------------------------------#
# ADDRESS CORRECTION - text when viewing the address correction screen    #
#-------------------------------------------------------------------------#

# Title for a page asking the user to check if their address is correct and check whether it matches one of the listed address suggestions
title.confirmAddress=Kumpirmahin ang iyong address
# Message explaining that the address the user provided couldn't be found when comparing it to a list of valid addresses.
content.confirmAddressLine1.v2=Kailangan ang kompirmasyon ng address.
# Message asking the user to check if their address is correct, or choose from the provided list of suggested valid addresses.
content.foundSimilarAddressLine2=Pakitingnan kung tama ang spelling ng address mo o pumili ng opsyon sa listahang ibinigay.
# Message asking the user to check if their address is correct and/or edit the address so that it's valid.
content.noValidAddressLine2=Pakitingnan kung tama ang spelling ng address mo at i-edit ito para magpatuloy.
# Heading for showing the user the address they provided earlier
content.addressEntered=Inilagay mong address:
# Text on dialog that shows a suggestion for the user's correct address when entered incorrectly.
content.suggestedAddress=Iminumungkahing address:
# Text on dialog that shows a suggestions for the user's correct address when entered incorrectly (and there is more than one).
content.suggestedAddresses=Mga iminumungkahing address:
# Text on a button to save the address that the user chose (either the original address they entered, or one of the suggested valid addresses)
button.confirmAddress=Kumpirmahin ang address

#----------------------------------------------------------------------------------------------------------#
# DROPDOWN QUESTION - text shown when answering a question where a user must select an option from a list. #
#----------------------------------------------------------------------------------------------------------#

# Placeholder text shown in a dropdown selector before the user has made a selection.
placeholder.noDropdownSelection=Pumili ng opsyon:

#------------------------------------------------------------------------------------------------------------------------------#
# PHONE QUESTION - text shown when answering a question where a user must select an option for country and enter phone number. #
#------------------------------------------------------------------------------------------------------------------------------#

label.phoneNumber=Ilagay ang Numero ng telepono
validation.phoneNumberRequired=Kinakailangan ang numero ng telepono
validation.phoneNumberMustContainNumbersOnly=Hindi puwedeng maglaman ng mga character na hindi numero ang numero ng telepono
validation.invalidPhoneNumberProvided=Invalid ang numero ng telepono na ito
validation.phoneMustBeLocalToCountry=Hindi nabibilang sa bansa ang ibinigay mong numero ng telepono

#----------------------------------------------------------------------------------------------------------#
# DATE QUESTION - text shown when answering a question where a user must select date. #
#----------------------------------------------------------------------------------------------------------#

validation.invalidDateFormat=Maglagay ng petsa sa tamang format
# Validation error when month, day, or year is missing from a memorable date (without the "Error: " prefix; fieldErrors adds that).
validation.incompleteDate=Please enter month, day and year.
# Date cannot be over specified years in past.
validation.dateBeyondAllowablePast=Maglagay ng petsa sa loob ng nakaraang {0} (na) taon
# Date cannot be over specified years in future.
validation.dateBeyondAllowableFuture=Maglagay ng petsa na hindi lalampas sa {0} (na) taon sa hinaharap
# Valdation error shown when the user enters a date in the past but the question requires a date later than the current date.
validation.futureDateRequired=Pagkatapos dapat ng petsa ngayong araw ang petsang ito
# Valdation error shown when the user enters a date that is earlier than the minimum allowed date.
validation.dateTooFarInPast=Pagkatapos dapat ng {0} ang petsang ito
# Validation error shown when the user enters a date in the future but the question requires a date earlier than the current date.
validation.pastDateRequired=Dapat mauna ang petsang ito kaysa sa petsa ngayong araw
# Validation error shown when the user enters a date that is later than the maximum allowed date.
validation.dateTooFarInFuture=Dapat mauna ang petsang ito kaysa sa {0}
# Validation error shown when the user enters a date that is before or after the allowed date range.
validation.dateNotInRange=Nasa pagitan dapat ng {0} at {1} ang petsa
validation.currentDateRequired=Ilagay ang petsa ngayon
# Validation hint shown when the year field does not contain exactly 4 digits.
validation.yearMustBeFourDigits=Mangyaring maglagay ng taon na may 4 na tambilang, halimbawa 1996.
# Validation error shown when the month was not selected.
validation.monthRequired=Mangyaring pumili ng buwan.
# Validation error shown when the day field was left blank.
validation.dayRequired=Mangyaring maglagay ng araw.
# Validation error shown when the day is outside 1-31 or is not a real day for the selected month.
validation.dayInvalid=Mangyaring maglagay ng balidong araw mula 1 hanggang 31.
# A month option when selecting a specific date from a dropdown menu.
option.memorableDate.January=01 - Enero
# A month option when selecting a specific date from a dropdown menu.
option.memorableDate.February=02 - Pebrero
# A month option when selecting a specific date from a dropdown menu.
option.memorableDate.March=03 - Marso
# A month option when selecting a specific date from a dropdown menu.
option.memorableDate.April=04 - Abril
# A month option when selecting a specific date from a dropdown menu.
option.memorableDate.May=05 - Mayo
# A month option when selecting a specific date from a dropdown menu.
option.memorableDate.June=06 - Hunyo
# A month option when selecting a specific date from a dropdown menu.
option.memorableDate.July=07 - Hulyo
# A month option when selecting a specific date from a dropdown menu.
option.memorableDate.August=08 - Agosto
# A month option when selecting a specific date from a dropdown menu.
option.memorableDate.September=09 - Setyembre
# A month option when selecting a specific date from a dropdown menu.
option.memorableDate.October=10 - Oktubre
# A month option when selecting a specific date from a dropdown menu.
option.memorableDate.November=11 - Nobyembre
# A month option when selecting a specific date from a dropdown menu.
option.memorableDate.December=12 - Disyembre
# A placeholder for the month dropdown menu when selecting a specific date.
placeholder.memorableDate=Piliin
# An error message that appears when the user tries to search by date without completing all the fields.
error.incompleteDate=Error: Ilagay ang buwan, petsa, at taon.
# An error message that appears when the user tries to enter a date of birth that is in the future.
validation.dobNotInPast=Kailangang nasa nakaraan ang Petsa ng Kapanganakan.
# An error message that appears when the user tries to enter a date of birth that is too far in the past.
validation.impossibleDob=Kailangang hindi hihigit sa 150 taon ang nakalipas ng Petsa ng Kapanganakan.

#--------------------------------------------------------------------------------------------------------#
# ENUMERATION QUESTION - text when viewing a question where a user must name entities, such as children. #
#--------------------------------------------------------------------------------------------------------#

# Text on a button an applicant would click to add another entity
button.addEntity=Idagdag {0}
# Text on a button an applicant would click to delete an entity
button.removeEntity=Alisin {0}
# Dialog text shown to the user when they choose to delete an entry that they added previously. The dialog asks them to confirm if they want to delete the entry and all data associated with it. {0} represents the type of entry being deleted. For example, users may be asked to list all cars they own or all children in their household, so {0} could be "car" or "child".
dialog.confirmDeleteAllButtonsSave=Sigurado ka bang gusto mong alisin ang {0} na ito? Ise-save ang pagbabagong ito kapag na-click mo ang "Suriin," "Nakaraan," o "Susunod" at mawawala ang lahat ng data na nauugnay sa {0} na ito.
validation.entityNameRequired=Maaari lamang ay maglagay ng halaga para sa bawat linya.
# Validation error that shows when an applicant uses a duplicate entity name
validation.duplicateEntityName=Maaari lamang ay maglagay ng natatangi na halaga para sa bawat linya.
# Error shown if the enumerator question has a maximum answer limit and the applicant enters too many values
validation.tooManyEntities=Maglagay ng hindi lalampas sa {0} (na) value.
# Error shown if the enumerator question has a minimum answer limit and the applicant enters too few values
validation.tooFewEntities=Maglagay ng hindi bababa sa {0} (na) value.
# Error shown in a list where the applicant types each entry, when they enter something that matches another row.
validation.duplicateListEntry=An identical entry already exists. Please enter a unique entry.
# Error shown in a list where the applicant picks an option on each row, when they pick an option already picked on another row.
validation.duplicateListOption=This option has already been selected. Please choose a different option.
# Error shown when the first name is left blank. In a list of people with one person on each row, {0} is who the list is collecting, as a singular noun such as "household member", and {1} is the row number, so "household member #1" names the first row.
validation.firstNameRequired.listItem=Enter the first name for {0} #{1}.
# Error shown when the last name is left blank. In a list of people with one person on each row, {0} is who the list is collecting, as a singular noun such as "household member", and {1} is the row number, so "household member #1" names the first row.
validation.lastNameRequired.listItem=Enter the last name for {0} #{1}.
# Error shown when the street address is left blank. In a list of addresses with one address on each row, {0} is what the list is collecting, as a singular noun such as "employer" or "previous home", and {1} is the row number, so "employer #1" names the first row.
validation.streetRequired.listItem=Enter the street name and number for {0} #{1}.
# Error shown when the city is left blank. In a list of addresses with one address on each row, {0} is what the list is collecting, as a singular noun such as "employer" or "previous home", and {1} is the row number, so "employer #1" names the first row.
validation.cityRequired.listItem=Enter the city for {0} #{1}.
# Error shown when the state is left blank. In a list of addresses with one address on each row, {0} is what the list is collecting, as a singular noun such as "employer" or "previous home", and {1} is the row number, so "employer #1" names the first row.
validation.stateRequired.listItem=Enter the state for {0} #{1}.
# Error shown when the ZIP code is not a valid 5-digit ZIP code. In a list of addresses with one address on each row, {0} is what the list is collecting, as a singular noun such as "employer" or "previous home", and {1} is the row number, so "employer #1" names the first row.
validation.invalidZipcode.listItem=Enter a valid 5-digit ZIP code for {0} #{1}.
# Error shown when the address is a PO Box, which is not accepted. In a list of addresses with one address on each row, {0} is what the list is collecting, as a singular noun such as "employer" or "previous home", and {1} is the row number, so "employer #1" names the first row.
validation.noPoBox.listItem=Enter a valid address for {0} #{1}. We do not accept PO Boxes.
# Error shown when no month is selected in a date. In a list of dates with one date on each row, {0} is what the list is collecting, as a singular noun such as "appointment", and {1} is the row number, so "appointment #1" names the first row.
validation.monthRequired.listItem=Select a month for {0} #{1}.
# Error shown when the day of a date is left blank. In a list of dates with one date on each row, {0} is what the list is collecting, as a singular noun such as "appointment", and {1} is the row number, so "appointment #1" names the first row.
validation.dayRequired.listItem=Enter a day for {0} #{1}.
# Error shown when the day of a date is not between 1 and 31. In a list of dates with one date on each row, {0} is what the list is collecting, as a singular noun such as "appointment", and {1} is the row number, so "appointment #1" names the first row.
validation.dayInvalid.listItem=Enter a valid day from 1 to 31 for {0} #{1}.
# Error shown when the year of a date does not have 4 digits. In a list of dates with one date on each row, {0} is what the list is collecting, as a singular noun such as "appointment", and {1} is the row number, so "appointment #1" names the first row.
validation.yearMustBeFourDigits.listItem=Enter a 4-digit year for {0} #{1}, for example 1996.
# Error shown when a date is not in a valid format. In a list of dates with one date on each row, {0} is what the list is collecting, as a singular noun such as "appointment", and {1} is the row number, so "appointment #1" names the first row.
validation.invalidDateFormat.listItem=Enter a date in the correct format for {0} #{1}.
# Error shown when the date must be today. In a list of dates with one date on each row, {0} is what the list is collecting, as a singular noun such as "appointment", and {1} is the row number, so "appointment #1" names the first row.
validation.currentDateRequired.listItem=Enter today''s date for {0} #{1}.
# Error shown when the date is too far in the past. In a list of dates with one date on each row, {0} is what the list is collecting, as a singular noun such as "appointment", and {1} is the row number, so "appointment #1" names the first row. {2} is a number of years.
validation.dateBeyondAllowablePast.listItem=Enter a date in the last {2} years for {0} #{1}.
# Error shown when the date is too far in the future. In a list of dates with one date on each row, {0} is what the list is collecting, as a singular noun such as "appointment", and {1} is the row number, so "appointment #1" names the first row. {2} is a number of years.
validation.dateBeyondAllowableFuture.listItem=Enter a date less than {2} years in the future for {0} #{1}.
# Error shown when the date must be after today. In a list of dates with one date on each row, {0} is what the list is collecting, as a singular noun such as "appointment", and {1} is the row number, so "appointment #1" names the first row.
validation.futureDateRequired.listItem=The date for {0} #{1} must be after today''s date.
# Error shown when the date must be before today. In a list of dates with one date on each row, {0} is what the list is collecting, as a singular noun such as "appointment", and {1} is the row number, so "appointment #1" names the first row.
validation.pastDateRequired.listItem=The date for {0} #{1} must be before today''s date.
# Error shown when the date is earlier than the earliest allowed date. In a list of dates with one date on each row, {0} is what the list is collecting, as a singular noun such as "appointment", and {1} is the row number, so "appointment #1" names the first row. {2} is the earliest allowed date.
validation.dateTooFarInPast.listItem=The date for {0} #{1} must be after {2}.
# Error shown when the date is later than the latest allowed date. In a list of dates with one date on each row, {0} is what the list is collecting, as a singular noun such as "appointment", and {1} is the row number, so "appointment #1" names the first row. {2} is the latest allowed date.
validation.dateTooFarInFuture.listItem=The date for {0} #{1} must be before {2}.
# Error shown when the date is outside the allowed range. In a list of dates with one date on each row, {0} is what the list is collecting, as a singular noun such as "appointment", and {1} is the row number, so "appointment #1" names the first row. {2} is the earliest allowed date and {3} is the latest.
validation.dateNotInRange.listItem=The date for {0} #{1} must be between {2} and {3}.
placeholder.entityName={0} Palayaw

#---------------------------------------------------------------------------------#
# FILEUPLOAD QUESTION - text when viewing a question where a user uploads a file. #
#---------------------------------------------------------------------------------#

# Validation error that shows when an applicant does not select a file to upload
validation.fileRequired=Maaari lamang ay pumili ng file.
# An error shown to the user if they upload a file that's too large. The error also asks them to upload a smaller file. {0} will be a number specifying the maximum size the file can be in megabytes. For example, "Please choose a file less than 100 MB".
validation.fileTooLarge=Masyadong malaki ang iyong file. Pumili ng file na wala pang {0} MB.
# Error shown when an applicant uploads more files than the maximum allowed.
validation.fileLimitReached=Hindi mai-upload ang file. Naabot na ang pinakamaraming bilang ng mga file.
# Shown when an HTMX file upload request fails (any non-success response).
validation.fileUploadRequestFailed=Hindi namin mai-upload ang iyong file. Mangyaring subukang muli.
# Text shown on a tag while a file is uploading.
label.uploading=Ina-upload
# Label applied to a list of uploaded files
label.uploadedFiles=Mga Na-upload na File

#---------------------------------------------------------------------#
# ID QUESTION - id specific to filling out a question. #
#---------------------------------------------------------------------#

# Validation errors that appear if a user enters an answer that is too long or too short.
validation.idTooLong=Dapat ay naglalaman ng hindi hihigit sa {0} na mga character.
validation.idTooShort=Dapat ay naglalaman ng hindi bababa sa {0} na mga character.
# Validation error that appears if a user enters an answer that is not a number
validation.numberRequired=Dapat ay naglalaman lamang ng mga numero.
validation.numberRequired.v2=Dapat maglaman lamang ng mga numerong 0-9.

#----------------------------------------------------------------------------------------------------------#
# MULTI-SELECT QUESTION - text shown when filling out a question with multiple answers, such as a checkbox #
#----------------------------------------------------------------------------------------------------------#

# Validation errors that are shown if a user selects too many or too few answers.
validation.tooFewSelections=Maaari lamang na pumili ng hindi bababa sa {0}.
# Error message that indicates the applicant has selected too many choices on the multi-select question
validation.tooManySelections.v2=Pumili ng hindi hihigit sa {0}.

#---------------------------------------------------#
# NAME QUESTION - text when viewing a name question #
#---------------------------------------------------#

# Name question labels - these are shown as the field label before an input box.
label.firstName=Pangalan
label.lastName=Apelyido
label.middleName=Gitnang pangalan
# Label for name suffix field in name question
label.nameSuffix=Suffix

# Option Junior for the name suffix dropdown
option.junior=Jr.
# Option Senior for the name suffix dropdown
option.senior=Sr.
# Option the first for the name suffix dropdown
option.first=I
# Option the second for the name suffix dropdown
option.second=II
# Option the third for the name suffix dropdown
option.third=III
# Option the forth for the name suffix dropdown
option.forth=IV
# Option the fifth for the name suffix dropdown
option.fifth=V

# Validation errors - these are shown if a user enters an invalid name.
validation.firstNameRequired=Maaari lamang na ilagay ang inyong pangalan.
validation.lastNameRequired=Maaari lamang na ilagay ang inyong apelyido.

#------------------------------------------------------------------------#
# NUMBER QUESTION - text specific to answering a question with a number. #
#------------------------------------------------------------------------#

# Validation errors that are shown when a user enters a number that is too big or too small, or a non-integer.
validation.numberTooBig=Dapat ay hindi hihigit sa {0}.
validation.numberTooSmall=Dapat ay hindi bababa sa {0}.
validation.numberNonInteger=Dapat ay naglalaman lamang ng mga numero.
validation.numberNonInteger.v2=Ang numero ay dapat isang positibong buong numero at maaari lang maglaman ng mga numerikal na karakter na 0-9. Ang pinakamahabang haba ay 19 na karakter.

#---------------------------------------------------------------------#
# TEXT QUESTION - text specific to filling out a question with words. #
#---------------------------------------------------------------------#

# Validation errors that appear if a user enters an answer that is too long or too short.
validation.textTooLong=Dapat ay naglalaman ng hindi hihigit sa {0} na mga character.
validation.textTooShort=Dapat ay naglalaman ng hindi bababa sa {0} na mga character.

#---------------------------------------------------------------------#
# YES/NO QUESTION - text specific to yes/no questions. #
#---------------------------------------------------------------------#

option.yes=Oo
option.no=Hindi
option.notSure=Hindi sigurado
option.maybe=Siguro

#-------------------------------------------------------------#
# MAP QUESTION - text specific to map questions.              #
#-------------------------------------------------------------#

# Text for map question apply filters button
map.applyFiltersButtonText=Mag-apply ng mga filter
# Aria label for next page pagination button
map.ariaLabelNextPage=Pumunta sa susunod na page ng mga lokasyon sa mapa
# Aria label for pagination list
map.ariaLabelPaginationList=Pahinasyon para sa mga lokasyon sa mapa
# Aria label for previous page pagination button
map.ariaLabelPreviousPage=Pumunta sa nakaraang page ng mga lokasyon sa mapa
# Header for the section showing available locations
map.availableLocations=Mga available na lokasyon
# Legend text for the map filters section
map.filterLegendText=Mga filter
# Aria label for pagination buttons
map.goToPage=Pumunta sa page {0} ng mga lokasyon sa mapa
# Link text for location details URLs
map.locationLinkText=Tingnan ang higit pang detalye
# The screen reader text on a link to view more details for a location. The variable represents the location name.
map.locationLinkTextSr=Tingnan ang higit pang detalye para sa {0}
# Text showing the count of displayed locations, with placeholders for current count and total count
map.locationsCount=Ipinapakita ang {0} hanggang {1} sa {2} (na) lokasyon
# Text showing the count of selected locations, with placeholders for current count and maximum allowed selections
map.locationsSelectedCount={0} sa {1} na maximum na lokasyon ang napili.
# Alt text for map region
map.mapRegionAltText=Interactive na mapa na nagpapakita ng mga lokasyon
# Text for map question selected button in popups
map.mapSelectedButtonText=Napili
# Message displayed when filter results return no locations
map.noResultsFound=Walang nakitang mga resulta. Pakisubukang ayusin ang mga filter mo.
# Message displayed when no locations have been selected yet
map.noSelectionsMessage=Walang piniling lokasyon.
# Sr only message displayed when page has changed
map.paginationStatus=Ipinapakita ngayon ang page {0} ng {1}.
# Text for map question reset filters button
map.resetFiltersButtonText=I-clear ang mga filter
# Heading for the section showing selected locations
map.selectedLocationsHeading=Mga piniling lokasyon
# Placeholder text for map question select button in popups
map.selectLocationButtonText=Pumili ng lokasyon
# Text showing the maximum number of locations that can be selected, with a placeholder for that number
map.selectLocations=Pumili ng hanggang {0} na lokasyon
# Placeholder text for map question select option dropdown
map.selectOptionPlaceholderText=- Pumili -
# Button text to switch from list view to map view on mobile
map.switchToMapView=Lumipat sa view ng mapa
# Button text to switch from map view to list view on mobile
map.switchToListView=Lumipat sa view ng listahan
# Screen reader text announcing that the view has been switched to map view
map.switchToMapViewSr=Inillipat na ang view sa mapa
# Screen reader text announcing that the view has been switched to list view
map.switchToListViewSr=Inilipat na ang view sa listahan
# Error message that indicates the applicant has selected too many locations
map.validation.tooManySelections=Mangyaring pumili ng hindi hihigit sa {0} na lokasyon.
# Error message that indicates the geojson could not be loaded and displayed to the applicant due to an internal error, with placeholders for html links to the homepage and contact us email
map.geoJsonErrorText = Ikinalulungkot namin na hindi namin maipakita ang tanong na ito sa ngayon. Pakisubukang bumalik sa aplikasyong ito sa ibang pagkakataon. Pansamantala, bumalik sa {0} o {1} at ituturo ka namin sa tamang direksyon.
map.contactUs = makipag-ugnayan sa amin
map.homepage = homepage
# screen reader text anouncing that a user cannot select any more locations with a placeholder for the total amount of locations they are allowed to select.
map.maxLocationsSelectedSr = Ang pinakamaraming {0} (na) lokasyon ang pinili. Upang magdagdag ng ibang lokasyon, mangyaring alisin ang pagkakapili ng kahit isa sa mga lokasyon na iyong napili.

#---------------------------------------------------------------------------#
# MAP QUESTION ADMIN EDIT - text specific to creating/editing map questions. #
#---------------------------------------------------------------------------#

# Button for adding a filter
map.addFilterButton=Magdagdag ng filter
# Subtitle text for adding filters
map.addFiltersSubtitle=Pumili ng hanggang anim na filter para gawing available sa mga aplikante.
# Title for filters section
map.addFiltersTitle=Mga filter
# Button for adding a tag
map.addTagButton=Magdagdag ng tag
# Subtitle text for adding a tag
map.addTagSubtitle=Magdagdag ng tag na ipapakita sa mga partikular na lokasyon kung saan tumutugma ang napiling key sa partikular na value. Kapag pumili ang aplikante ng kahit isa sa mga lokasyong ito, opsyonal na magpakita ng alerto sa lugar ng Mga Piniling Lokasyon.
# Title for tag section
map.addTagTitle=Tag
# Screen reader label of the button that deletes a filter
map.deleteFilterAriaLabel=Delete filter
# Screen reader label of the button that deletes a tag
map.deleteTagAriaLabel=Delete tag
# Label for display name field
map.displayNameLabel=Pangalan na ipapakita
# Label for key field
map.keyLabel=Key
# Error message when a configured key is not found in the GeoJSON data
map.keyNotFoundError=Error: Hindi nakita ang key. Mangyaring pumili ng ibang key.
# Help text for location address field
map.locationAddressHelpText=Piliin kung aling key ang kumakatawan sa address ng lokasyon.
# Label for location address key field
map.locationAddressLabel=Key ng address
# Help text for location details URL field
map.locationDetailsUrlHelpText=Piliin kung aling key ang kumakatawan sa URL ng mga detalye ng lokasyon.
# Label for location detail URL key field
map.locationDetailsUrlLabel=URL key para sa tingnan ang higit pang detalye 
# Help text for location name field
map.locationNameHelpText=Piliin kung aling key ang kumakatawan sa pangalan ng lokasyon.
# Label for location name key field
map.locationNameLabel=Key ng pangalan
# Label for maximum number of locations field
map.maxLocationSelectionsLabel=Maximum na pagpili ng lokasyon
# Tooltip on the asterisk that marks a required field.
map.requiredTooltip=required
# Label for setting text field
map.settingTextLabel=Text ng alerto
# Label for value field
map.valueLabel=Value
# Text on a grey square that indicates where a map will appear once a question has been published
map.mapPreviewText=Ipapakita ang mapa dito

#------------------------------------------------------------------------------#
#  ADMIN QUESTIONS LIST                                                        #
#------------------------------------------------------------------------------#

# Heading of the page that lists all questions.
adminQuestionsList.heading=All questions
# Button that opens a menu of question types to create.
adminQuestionsList.createQuestion=Create new question
# Button that downloads every question in the question bank as a CSV file.
adminQuestionsList.exportCsv=Export all questions to CSV
# Label and placeholder of the field that filters the list of questions.
adminQuestionsList.search=Search questions
# Label of the selector that changes the order of the questions.
adminQuestionsList.sortBy=Sort by
# Button next to the field that filters the list of questions.
adminQuestionsList.searchButton=Search
# Heading above the universal questions, which are standardized questions recommended for all programs.
adminQuestionsList.universal.heading=Universal questions
# Advice shown above the list of universal questions.
adminQuestionsList.universal.recommendation=We recommend using Universal questions in your program for all personal and contact information questions.
# Heading above the questions that are not universal questions.
adminQuestionsList.other.heading=All other questions
# Heading above the questions that will be archived the next time programs are published.
adminQuestionsList.archived.heading=Marked for archival
# Number of questions in the list. {0} is a number.
adminQuestionsList.total=Total questions: {0}
# Screen reader label of the button that closes a dialog.
adminQuestionsList.modal.close=Close
# Warning shown above the list of programs that use a question the admin tried to archive.
adminQuestionsList.programs.cannotArchive=This question cannot be archived since there are still programs using it. Please remove all usages from the below programs before attempting to archive.
# Text preceding a list of programs that use a question.
adminQuestionsList.programs.used=This question is used in:
# Text preceding a list of programs whose draft adds a question.
adminQuestionsList.programs.added=This question is added to:
# Text preceding a list of programs whose draft removes a question.
adminQuestionsList.programs.removed=This question is removed from:
# Note shown below the list of programs that use a question.
adminQuestionsList.programs.refreshNote=Note: This list does not automatically refresh. If edits are made to a program in a separate tab, they won''t be reflected until the page has been refreshed.
# Question asked before a draft of a question is discarded.
adminQuestionsList.discard.confirm=Are you sure you want to discard this draft?
# Button that confirms discarding a draft of a question.
adminQuestionsList.discard.button=Discard
# Button that shows which programs use a question.
adminQuestionsList.card.seeList=See list
# Label preceding the administrative identifier of a question.
adminQuestionsList.card.adminId=Admin ID:
# Label preceding the note admins wrote about a question.
adminQuestionsList.card.adminNote=Admin note:
# Text preceding the date a question was last edited.
adminQuestionsList.card.editedOn=Edited on
# Shown when a question has been translated into all supported languages.
adminQuestionsList.card.translationComplete=Translation complete
# Shown when a question is missing translations.
adminQuestionsList.card.translationIncomplete=Translation incomplete
# Button that opens the form for editing a question.
adminQuestionsList.card.edit=Edit
# Screen reader label of the button that opens a menu of actions for a question.
adminQuestionsList.card.moreActions=More actions
# Menu item that opens the translations of a question.
adminQuestionsList.card.manageTranslations=Manage translations
# Menu item that discards the draft of a question.
adminQuestionsList.card.discardDraft=Discard Draft
# Menu item that archives a question.
adminQuestionsList.card.archive=Archive
# Menu item that restores an archived question.
adminQuestionsList.card.restore=Restore archived

#------------------------------------------------------------------------------#
#  ADMIN QUESTION FORM - text for creating and editing questions               #
#------------------------------------------------------------------------------#

# Note at the top of the question form. {0} is a red asterisk.
adminQuestionForm.requiredFieldsNote=Note: Fields marked with a {0} are required.
# Heading above the fields applicants can see.
adminQuestionForm.applicantSection.heading=Visible to applicants
# Explanation shown when a question belongs to an enumerator, a question that asks applicants to list entities such as household members.
adminQuestionForm.repeated.description=By selecting an enumerator, you are creating a repeated question - a question that is asked for each repeated entity enumerated by the applicant.
# One sentence split around its formatted words: "Please reference the ... by using "$this" in the questions text and optionally the help text." This is the part before "$this".
adminQuestionForm.repeated.reference.beforeThis=Please reference the applicant-defined repeated entity name to give the applicant context on which repeated entity they are answering the question for by using
# One sentence split around its formatted words: "Please reference the ... by using "$this" in the questions text and optionally the help text." This is the part between "$this" and "question's text".
adminQuestionForm.repeated.reference.beforeQuestionText=in the
# One sentence split around its formatted words: "Please reference the ... by using "$this" in the questions text and optionally the help text." This is the bold text naming the first field.
adminQuestionForm.repeated.reference.questionText=question''s text
# One sentence split around its formatted words: "Please reference the ... by using "$this" in the questions text and optionally the help text." This is the part between "question's text" and "help text."
adminQuestionForm.repeated.reference.beforeHelpText=and optionally the
# One sentence split around its formatted words: "Please reference the ... by using "$this" in the questions text and optionally the help text." This is the bold text naming the second field.
adminQuestionForm.repeated.reference.helpText=help text.
# Text before the examples "$this.parent" and "$this.parent.parent".
adminQuestionForm.repeated.parents.beforeExamples=To reference the repeated entities containing this one, use
# Text after the examples "$this.parent" and "$this.parent.parent".
adminQuestionForm.repeated.parents.afterExamples=, etc.
# Label of the field for the question applicants are asked.
adminQuestionForm.questionText=Question text displayed to the applicant
# Label of the field for text that helps applicants answer the question.
adminQuestionForm.helpText=Question help text displayed to the applicant
# Label of the field for uploading an image shown with the question.
adminQuestionForm.image.upload=Image upload
# Text before the name of the image already uploaded for the question.
adminQuestionForm.image.existing.beforeFileName=A file is currently uploaded for this question:
# Text after the name of the image already uploaded for the question.
adminQuestionForm.image.existing.afterFileName=. Selecting a new file will replace it.
# Hint for the image upload field. {0} is a number of megabytes.
adminQuestionForm.image.maxSize=The maximum size for image upload is {0}MB.
# Button that deletes the image uploaded for the question.
adminQuestionForm.image.delete=Delete image
# Heading above the fields applicants cannot see.
adminQuestionForm.adminSection.heading=Visible to administrators only
# Label of the field for the unique name of a new question.
adminQuestionForm.adminId.new=Administrative identifier. This value can''t be changed later
# Hint for the field for the unique name of a new question.
adminQuestionForm.adminId.hint=This will be used to identify questions in the API and CSV export. It will be formatted so that white spaces are replaced with underscores, uppercase letters are converted to lowercase and all non-alphabetic characters are stripped.
# Text preceding a preview of how the unique name of the question appears in the API.
adminQuestionForm.adminId.apiPreview=Visible in the API as:
# Label of the unique name of an existing question.
adminQuestionForm.adminId.existing=Administrative identifier. This value can''t be changed
# Label of the field for a note about the question that only admins see.
adminQuestionForm.adminNote=Question note for administrative use only
# Label of the selector for the enumerator the question belongs to.
adminQuestionForm.enumerator=Question enumerator
# Label of the field for the URL that provides the locations of a map question.
adminQuestionForm.geoJson.url=GeoJSON Endpoint URL
# Hint for the field for the URL that provides the locations of a map question.
adminQuestionForm.geoJson.hint=URL must be entered in order to configure question settings below.
# Heading above the settings of the question.
adminQuestionForm.settings.heading=Question settings
# Heading above the setting that makes the question a universal question.
adminQuestionForm.universal.heading=Universal question
# Explanation of universal questions.
adminQuestionForm.universal.description=Universal questions will be recommended as a standardized type of question to be added to all programs.
# Label of the toggle that makes the question a universal question.
adminQuestionForm.universal.toggle=Set as a universal question
# Heading above settings that mark the question as asking for information about the applicant, such as their name or email.
adminQuestionForm.primaryApplicantInfo.heading=Primary applicant information
# Shown when the primary applicant information settings are unavailable.
adminQuestionForm.primaryApplicantInfo.notUniversal=You cannot make this question a Primary applicant information question because the question is not a Universal question.
# Heading above the settings that control whether answers are in the demographic export.
adminQuestionForm.demographic.heading=Demographic data privacy settings
# Explanation of the demographic export settings.
adminQuestionForm.demographic.description=The setting below only controls what is exported in the demographic export. Answers are always exported via the API.
# Option that leaves answers out of the demographic export.
adminQuestionForm.demographic.exclude=Don''t include in demographic export
# Option that includes answers in the demographic export.
adminQuestionForm.demographic.include=Include in demographic export
# Option that includes answers in the demographic export in a form that hides their original value.
adminQuestionForm.demographic.obfuscate=Obfuscate and include in demographic export
# Text before the documentation link below the demographic export settings.
adminQuestionForm.demographic.learnMore.beforeLink=Learn more about each of the demographic data export settings in the
# Visible text of the documentation link below the demographic export settings.
adminQuestionForm.demographic.learnMore.linkText=documentation
# Text after the documentation link below the demographic export settings.
adminQuestionForm.demographic.learnMore.afterLink=.
# Heading above the settings that control whether applicants see the question.
adminQuestionForm.displayMode.heading=Display Mode
# Explanation of the display mode settings.
adminQuestionForm.displayMode.description=This controls whether or not the question is visible to Applicants.
# Option that shows the question to applicants.
adminQuestionForm.displayMode.visible=Visible - Shown to Applicants
# Option that hides the question from applicants.
adminQuestionForm.displayMode.hidden=Hidden - Not shown to Applicants
# Button that leaves the question form or closes a dialog without saving.
adminQuestionForm.cancel=Cancel
# Button that creates the question.
adminQuestionForm.create=Create
# Button that saves changes to the question.
adminQuestionForm.update=Update
# Question asked before a question stops being a universal question.
adminQuestionForm.removeUniversal.heading=Are you sure you want to remove this question from the universal questions set?
# Explains what happens when a question stops being a universal question. {0} is the type of question, such as "Text".
adminQuestionForm.removeUniversal.description=This question will no longer be set as a recommended {0} question.
# Button that confirms a question should stop being a universal question.
adminQuestionForm.removeUniversal.confirm=Remove from universal questions
# Screen reader label of the button that closes a dialog.
adminQuestionForm.close=Close
# Label of the field for the unique name of an answer option.
adminQuestionForm.option.adminId=Admin ID
# Label of the field for the text of an answer option.
adminQuestionForm.option.text=Option Text
# Text before a "see how it works" link. Markdown is a format for styling text.
adminQuestionForm.option.markdown=Some markdown is supported,
# Label of the field for the number of points an answer option is worth.
adminQuestionForm.option.score=Score
# Screen reader label of the button that moves an answer option up in the list.
adminQuestionForm.option.moveUp=move up
# Screen reader label of the button that deletes an answer option.
adminQuestionForm.option.delete=delete
# Screen reader label of the button that moves an answer option down in the list.
adminQuestionForm.option.moveDown=move down
# Button that adds an answer option to the question.
adminQuestionForm.option.add=Add answer option
# Question for the Yes/No setting that controls whether applicants can enter post office box addresses.
adminQuestionForm.address.allowPoBox=Allow post office boxes?
# Label of the field for the fewest options applicants must select.
adminQuestionForm.checkbox.minChoices=Minimum number of choices required
# Label of the field for the most options applicants can select.
adminQuestionForm.checkbox.maxChoices=Maximum number of choices allowed
# Heading above the settings that limit which dates applicants can enter.
adminQuestionForm.date.heading=Validation parameters
# Explanation of the settings that limit which dates applicants can enter.
adminQuestionForm.date.description=Set the parameters for allowable values for this date question below.
# Label of the selector for the earliest date applicants can enter.
adminQuestionForm.date.start=Start date
# Option that sets no limit on the earliest date.
adminQuestionForm.date.anyPast=Any past date
# Label of the selector for the latest date applicants can enter.
adminQuestionForm.date.end=End date
# Option that sets no limit on the latest date.
adminQuestionForm.date.anyFuture=Any future date
# Option that limits dates to the day the applicant applies.
adminQuestionForm.date.applicationDate=Current date of application
# Option that limits dates to one the admin enters.
adminQuestionForm.date.custom=Custom date
# Label of the field for what applicants are asked to list, such as household members.
adminQuestionForm.enumerator.entityType=Repeated entity type (What are we enumerating?)
# Label of the field for the most files applicants can upload.
adminQuestionForm.fileUpload.maxFiles=Maximum number of file uploads
# Label of the field for the fewest characters an answer can have.
adminQuestionForm.text.minLength=Minimum length
# Label of the field for the most characters an answer can have.
adminQuestionForm.text.maxLength=Maximum length
# Label of the field for the smallest number applicants can enter.
adminQuestionForm.number.min=Minimum value
# Label of the field for the largest number applicants can enter.
adminQuestionForm.number.max=Maximum value
# Explanation of which phone numbers a phone question accepts.
adminQuestionForm.phone.description=This supports only US and CA phone numbers. If you need other international numbers, please use a Text question.
# Label above the answer options a yes/no question can show.
adminQuestionForm.yesNo.selectOptions=Select answer options
# Label preceding the unique name of an answer option.
adminQuestionForm.yesNo.adminId=Admin ID:
# Label preceding the text of an answer option.
adminQuestionForm.yesNo.optionText=Option text:

#------------------------------------------------------------------------------#
#  ADMIN QUESTION TRANSLATIONS                                                 #
#------------------------------------------------------------------------------#

# Screen reader label of the links that switch which language is being translated.
adminQuestionTranslations.languageNav.ariaLabel=Translation language
# Heading above the question text that can be translated.
adminQuestionTranslations.details.heading=Applicant-visible question details
# Link to edit the original English text of the question.
adminQuestionTranslations.details.editDefault=(edit default)
# Shown instead of answer options for yes/no questions, which are already translated.
adminQuestionTranslations.yesNoNote=Yes/No question options are pre-translated.
# Heading above the answer options that can be translated.
adminQuestionTranslations.answerOptions.heading=Answer options
# Heading above the map question settings that can be translated.
adminQuestionTranslations.settings.heading=Settings
# Text before the "see how it works" link. Markdown is a format for styling text.
adminQuestionTranslations.markdown.beforeLink=Markdown is supported,
# Visible text of the link to an explanation of markdown.
adminQuestionTranslations.markdown.linkText=see how it works
# Label above the original English text of a field being translated.
adminQuestionTranslations.englishText=English text:

#---------------------------------------------------------------------#
# MULTI OPTION QUESTION ADMIN EDIT - text specific when creating/editing a multi option question. #
#---------------------------------------------------------------------#

# Validation errors that appear if an admin leaves a multi option question blank.
adminValidation.multiOptionEmpty=Ang mga katanungan na maraming pagpipiliang opsyon ay hindi maaaring magkaroon ng mga blanko na mga opsyon.
# An error messaging saying that the admin name (a unique, admin-facing identifier) that the admin just entered is invalid.
adminValidation.multiOptionAdminError=Maliliit na titik, numero, underscore, at gitling lang ang puwedeng gamitin para sa mga pangalan ng admin.

#---------------------------------------------------------------------#
# STATIC QUESTION IMAGE TEXTS - text that is shown on the applicant facing page when a question has a static image attatched.
#---------------------------------------------------------------------#

#Label shown to enlarge an image in the questions screen
staticQuestion.imageEnlargeText = Palakihin ang larawan

# Label shown to indicate that an image will open in a new tab
staticQuestion.enlargeImageScreenReaderText=magbubukas sa bagong tab

#----------------------------------#
# ERRORS - various error messages  #
#----------------------------------#

error.notFoundTitle=Hindi namin nahanap ang page na sinubukan mong puntahan
error.notFoundDescription=Bumalik o pumunta ulit sa {0}
error.notFoundDescriptionLink=homepage
# The title on the error page that is show to the user in large font
error.internalServerTitle.v2=Nagkaroon ng error
# The subtitle on the error page that is show to the user in medium font
error.internalServerSubtitle=Pasensya na, nagkaroon ng internal error sa aming system.
# Additional information about the error that is shown to the user in small font
error.internalServerDescription=Mangyaring makipag-ugnayan sa tagasuportang teknikal para sa tulong sa {0} at isama ang error ID na ito {1}.
# A button redirecting the user to the homepage
error.internalServerHomeButton=Pumunta sa homepage
# A message to the user indicating what the status code is of the error that was thrown, for example 404 or 500
error.statusCode=Error code: {0}

#-------------------------------------------------------------#
# EMAILS - boilerplate text contained in emails sent to users #
#-------------------------------------------------------------#

# Bottom of the body of the email sent automatically on application submission
email.loginToCiviform=Mag-log in sa CiviForm sa {0}
# Subject of the email sent automatically on application submission
email.applicationReceivedSubject=Natanggap na ang iyong aplikasyon sa programang {0}
# Body of the email sent automatically on application submission
email.applicationReceivedBody=Natanggap na ang aplikasyon mo sa programang {0}. {1} ang applicant ID mo at {2} ang application ID
# Subject of the email sent to the TI on application submission
email.tiApplicationSubmittedSubject=Nagsumite ka ng aplikasyon para sa programang {0} sa ngalan ng aplikanteng si {1}
# Body of the email sent to the TI on application submission
email.tiApplicationSubmittedBody=Natanggap na ang aplikasyon sa programang {0} bilang aplikanteng si {1}, at {2} ang application ID.
# Link at the bottom of the email sent to the TI on application submission
email.tiManageYourClients=Pamahalaan ang iyong mga client sa {0}.
# Subject of the email sent to an applicant when the status of their application has changed
email.applicationUpdateSubject=Update sa iyong aplikasyong {0}
# Subject of the email sent to a TI when they change the status of an application
email.tiApplicationUpdateSubject=Update sa aplikasyon para sa programang {0} sa ngalan ng aplikanteng si {1}
# Body of the email sent to a TI when they change the status of an application
email.tiApplicationUpdateBody=Ang status para sa aplikanteng si {0} sa programang {1} ay naging {2}.

#------------------------------------------------------------------------------#
# GOVERNMENT BANNER - text explaining that CF is an official government site #
#------------------------------------------------------------------------------#

banner.title=Isa itong opisyal na website ng pamahalaan.
banner.link=Ganito mo malalaman
banner.govWebsiteSectionHeader=Gumagamit ang mga opisyal na website ng .gov
banner.govWebsiteSectionContent=Ang mga address ng website na nagtatapos sa .gov ay pagmamay-ari ng mga opisyal na organisasyon ng pamahalaan sa United States.
banner.httpsSectionHeader=Gumagamit ng HTTPS ang mga secure na .gov na website
banner.httpsSectionContent=Ang lock na ( {0} ) o https:// ay nangangahulugang ligtas kang nakakonekta sa .gov na website. Magbahagi lang ng sensitibong impormasyon sa mga opisyal at secure na website.

#----------------------------------------------------------------------------------------#
# NOT PRODUCTION BANNER - text explaining that this site is not a production environment #
#----------------------------------------------------------------------------------------#

# A stern message shown to the user to make it clear this is a test site only
banner.notForProductionBannerLine1=Para lang sa layunin ng pagsubok ang site na ito. Huwag maglagay ng personal na impormasyon.
# A friendly message shown to the user with a call to action to go to the production site link provided in {0}
banner.notForProductionBannerLine2=Para mag-apply sa isang program o serbisyo, pumunta sa {0}.

#------------------------------------------------------------------------------#
# GUEST BANNER - alert explaining that user is logged in as a guest #
#------------------------------------------------------------------------------#
# A message in an alert about ending their session when they are finished. The placeholder in {0} will be a link with the text 'end your session'.
banner.guestBannerText=Pagkatapos mong mag-apply, {0} para protektahan ang iyong data.
# A call to action within another message that will be a link to end your guest session.
banner.endYourSession=tapusin ang session mo
# A message letting the user know how long their session will last before they are logged out automatically. The placeholder will be a phrase like "2 hours and 30 minutes" or "30 minutes".
banner.sessionExpiration=Awtomatikong mag-e-expire ang session mo pagkatapos ng {0} mula sa simula ng session mo, kaya paki-log in o isumite ang aplikasyon mo bago ang oras na iyon para maiwasang mawala ang iyong progreso.
# Phrases that combine hours and minutes for the session expiration message.
banner.hourAndMinutes=1 na oras at {0} na minuto
banner.hourAndMinute=1 na oras at 1 na minuto
banner.hoursAndMinutes={0} na oras at {1} na minuto
banner.hoursAndMinute={0} na oras at 1 na minuto
# Amount of time in hours or minutes for the session expiration message.
banner.minutes={0} na minuto
banner.hours={0} na oras
banner.hour=1 na oras
banner.minute=1 na minuto

#------------------------------------------------------------------------------#
# DATA SECURITY BANNER - alert explaining data protection to users             #
#------------------------------------------------------------------------------#

# Header for data security banner alert
label.immigrationStatusInfoBanner.heading=Tinatanggap ang mga imigrante at refugee dito
# Aria-label for data security banner alert
label.immigrationStatusInfoBanner.label=Alerto sa impormasyon tungkol sa katayuan sa imigrasyon
# Text in the data security banner explaining how user data is protected when no learn more link is configured
banner.immigrationStatusInfoBanner.body=Hindi kami magtatanong tungkol sa iyong pagkamamamayan o katayuan sa imigrasyon.
# Text in the data security banner explaining how user data is protected - the placeholder says 'here' and is a link to more information
banner.immigrationStatusInfoBanner.bodyWithLink=Hindi kami magtatanong tungkol sa iyong pagkamamamayan o katayuan sa imigrasyon. Maaari mong dagdagan ang iyong nalalaman {0}.
# Link for more info about the data security banner
banner.immigrationStatusInfoBanner.linkText=dito

#------------------------------------------------------------------------------#
# DEMO BANNER - alert explaining that this is a demo environment               #
#------------------------------------------------------------------------------#

# Header for demo banner alert
label.demoBanner.heading=Demo: {0}
# Aria-label for demo banner
label.demoBanner.label=Impormasyon tungkol sa demo na mode
# Count of remaining days for the demo environment (singular)
banner.demoBanner.dayRemaining=1 araw ang natitira
# Count of remaining days for the demo environment (plural)
banner.demoBanner.daysRemaining={0} (na) araw ang natitira

#------------------------------------------------------------------------------#
# CATEGORIES - tags that admins can choose to specify the type of program #
# Note for developers: these messages aren't used in static text, but instead they #
#  are seeded into the database, since these will be admin defined in the future #
#------------------------------------------------------------------------------#

# A tag used to filter the list of programs down to those that are related to childcare.
category.tag.childcare=Pangangalaga ng Bata

# A tag used to filter the list of programs down to those that are related to economy.
category.tag.economic=Pang-ekonomiya

# A tag used to filter the list of programs down to those that are related to education.
category.tag.education=Edukasyon

# A tag used to filter the list of programs down to those that are related to employment.
category.tag.employment=Pagtatrabaho

# A tag used to filter the list of programs down to those that are related to food.
category.tag.food=Pagkain

# A tag used to filter the list of programs down to those that have a general purpose.
category.tag.general=Pangkalahatan

# A tag used to filter the list of programs down to those that are related to healthcare.
category.tag.healthcare=Pangangalagang Pangkalusugan

# A tag used to filter the list of programs down to those that are related to housing.
category.tag.housing=Pabahay

# A tag used to filter the list of programs down to those that are related to the Internet.
category.tag.internet=Internet

# A tag used to filter the list of programs down to those that are related to the military.
category.tag.military=Militar

# A tag used to filter the list of programs down to those that are related to training.
category.tag.training=Pagsasanay

# A tag used to filter the list of programs down to those that are related to transportation.
category.tag.transportation=Transportasyon

# A tag used to filter the list of programs down to those that are related to utilities.
category.tag.utilities=Mga Utility

# A tag used to filter the list of programs down to those that are related to military veterans.
category.tag.veteran=Beterano

# An aria-label for screen readers that helps provide context for the category tags.
ariaLabel.categories=Mga Kategorya

#------------------------------------------------------------------------------#
#  Session timeout messages                                                    #
#------------------------------------------------------------------------------#

# Title of the warning modal that appears when the user has been inactive for a while
session.inactivity.warning.title=Babala sa Kawalan ng Aktibidad ng Session
# Title of the session timeout warning modals
session.warning.title=Malapit nang matapos ang sesyon
# Text on a button on a session ending soon modal that gives users the options to save and log in
session.login.button.loggedIn=Mag-log in
session.login.button.guest=Mag-log in o gumawa ng account
# Message shown in a modal asking the user if they want to extend their session due to inactivity
session.inactivity.warning.message=Mag-e-expire ang iyong session dahil sa kawalan ng aktibidad. Gusto mo bang i-extend ang iyong session?
# Title of a modal dialog displayed when a user's session is about to expire due to session length limit
session.length.warning.title=Babala sa Tagal ng Session
# Message shown in a modal warning the user their session will end soon due to session length limit
session.length.warning.message=Malapit nang mag-expire ang iyong session dahil sa tagal. I-save ang iyong gawa at mag-log in ulit kung kailangan.
# Text on a button that allows users to extend their session when shown timeout warnings
session.extend.button=I-extend ang Session
# Success message shown when the user's session is successfully extended after clicking the extend button
session.extended.success=Na-extend na ang session
# Error message shown when there was a problem extending the user's session
session.extended.error=Hindi na-extend ang session
# Message shown to guest users warning that their session is about to expire due to session length
session.length.warning.message.guest=Malapit nang matapos ang iyong sesyon. Mangyaring i-save ang iyong trabaho at mag-log in o gumawa ng account upang magpatuloy.
# Message shown to logged-in users warning that their session is about to expire due to session length
session.length.warning.message.loggedIn=Malapit nang matapos ang iyong sesyon. Mangyaring i-save ang iyong trabaho at mag-log in muli upang magpatuloy. Hindi mawawala ang iyong nagawa na sa application.

#------------------------------------------------------------------------------#
#  ADMIN PROGRAM BLOCK EDIT                                                    #
#------------------------------------------------------------------------------#

# A screen reader label for the arrow icon shown on child screens in the block order panel, indicating the screen is indented under its parent screen.
ariaLabel.indentedPage=Naka-indent na pahina
# Heading for the list set creation method radio buttons
heading.repeatedSet.creationMethod=Paraan ng paggawa ng grupo ng listahan
# Option for allowing an admin to create a new list set
option.repeatedSet.createNew=Gumawa ng bago
# Option for allowing an admin to choose an existing list set
option.repeatedSet.chooseExisting=Piliin ang umiiral
# Label for the new list set form
label.repeatedSet.newSetForm=Gumawa ng bagong grupo ng listahan
# Label for the text input field asking what type of entity users will be listing (e.g., household members)
input.repeatedSet.listedEntity=Ano ang inililista?
# Label for the text input field asking for the admin identifier of the list set
input.repeatedSet.adminId=ID ng admin ng grupo ng listahan
# A text input field asking admins for the text that will prompt applicants to list out the entity
input.repeatedSet.questionText=Teksto ng prompt
# Autofill suggestion template shown in the admin ID field when applicant selects a listed entity. {0} is the listed entity name.
input.repeatedSet.adminIdAutofillSuggestion=Grupo ng listahan ng {0}
# Autofill suggestion template shown in the question text field when applicant selects a listed entity. {0} is the listed entity name.
input.repeatedSet.questionTextAutofillSuggestion=Mangyaring idagdag ang bawat {0}.
# A text input field for admins to add a hint that will help applicants decide what entities to list out
input.repeatedSet.hintText=Teksto ng pahiwatig
# A form field where admins set the minimum number of entities that applicants must list
input.repeatedSet.minEntities=
# A form field where admins set the maximum number of entities that applicants can list
input.repeatedSet.maxEntities=
# A form field where admins set the minimum number of items or people that applicants must add to a list set
input.repeatedSet.minListCount=Pinakamababang bilang ng mga listahan
# A form field where admins set the maximum number of items or people that applicants can add to a list set
input.repeatedSet.maxListCount=Pinakamataas na bilang ng mga listahan
# Label for the field on the new list set form where an admin will select the question that the user will complete first in the enumerator flow
label.repeatedSet.initialQuestion=Unang tanong
# First paragraph of the description explaining what the initial question is, shown on the new list set form and on the card for adding an initial question to an existing list set
description.repeatedSet.initialQuestion=Magdagdag ng tanong na tumutukoy sa bawat item o tao. Halimbawa, kung ang mga aplikante ay naglilista ng mga miyembro ng sambahayan, magdagdag ng tanong upang kolektahin ang pangalan ng bawat miyembro.
# Second paragraph explaining what the initial question is. Questions are data items that can be reused. A list set is a collection of answers to the same initial question.
description.repeatedSet.initialQuestionCopy=Kung pipili ka ng isang umiiral na tanong, ise-save ng sistema ang isang kopya para sa grupo ng listahang ito sa imbakan ng mga tanong. Ang orihinal ay mananatiling hindi nagbabago.
# Third paragraph explaining what the initial question is, shown in italics, explaining which prompt and hint text applicants see
description.repeatedSet.initialQuestionNote=Paalala: Makikita ng mga aplikante ang teksto ng prompt at pahiwatig para sa iyong grupo ng listahan sa halip na ang sariling teksto ng prompt at pahiwatig para sa tanong na ito.
# Label shown before the initial question's admin ID in the "Initial question" section of the enumerator question edit form
label.repeatedSet.initialQuestionAdminId=ID ng Admin:
# Description in the "Initial question" section of the enumerator question edit form, explaining what the initial question is
description.repeatedSet.initialQuestionAdminId=Ginagamit ng mga aplikante ang tanong na ito upang idagdag ang bawat item o tao sa grupo ng listahan.
# Warning shown on the list set screen after an admin picks an initial question for a list set that does not have one yet, before they save it
alert.repeatedSet.backfillSaveWarning=Hindi mo magagawang alisin ang unang tanong pagkatapos mo itong i-save.
# Shown before the save warning when exactly one other program also uses this list set. {0} is "1 program", shown in bold
alert.repeatedSet.backfillSaveWarningOneProgram=Ia-update din nito ang {0} na gumagamit ng grupo ng listahang ito.
# Shown before the save warning when several other programs also use this list set. {0} is the number of programs with the word "programs", shown in bold
alert.repeatedSet.backfillSaveWarningPrograms=Ia-update din nito ang {0} na gumagamit ng grupo ng listahang ito.
# The number of other programs that use a list set, shown in bold inside the save warning when exactly one program does
text.repeatedSet.backfillProgramCountOne=1 programa
# The number of other programs that use a list set, shown in bold inside the save warning when several programs do. {0} is the number of programs
text.repeatedSet.backfillProgramCountMany={0} (na) programa
# Button that saves the picked initial question onto an existing list set
button.repeatedSet.initialQuestion.save=I-save ang unang tanong
# Alert shown to notify admins that repeated-screen questions are blocked until an enumerator question is saved.
alert.repeatedSet.addQuestionDisabled=Magdagdag ng grupo ng listahan bago ka magdagdag ng mga inuulit na tanong. Pumunta sa {0} upang magdagdag ng isa.
# Clickable link text. It replaces {0} in the sentence "Add a list set before you add repeated questions. Go to the {0} to add one." Clicking it takes the user back to the screen where they set up the list.
link.repeatedSet.previousScreen=naunang screen
# Alert shown when the admin submits the new list set form but selected an initial question that is now archived.
alert.repeatedSet.initialQuestionArchived=Ang unang tanong ay nai-archive na. Pumili ng bagong unang tanong
# Alert shown when the admin submits the new list set form but selected an initial question that can not be found.
alert.repeatedSet.initialQuestionNotFound=Hindi nakita ang unang tanong. Pumili ng bagong unang tanong
# Alert shown when the admin submits the new list set form without selecting an initial question.
alert.repeatedSet.initialQuestionRequired=Mangyaring magdagdag ng unang tanong
# Alert shown to notify admin that creating a new list set will add a new question to the question bank
alert.repeatedSet.newQuestion=Kapag ginawa mo ang grupo ng listahang ito, ise-save ito ng sistema sa imbakan ng mga tanong.
# Alert shown in the question bank section listing repeated questions that are already associated with this list set
alert.repeatedSet.previouslyUsed=Ang mga tanong na kabilang sa ibang grupo ng listahan ay hindi magagamit. 
# Submission button for creating a new list set
button.repeatedSet.submitNew=Gumawa ng grupo ng listahan
# Button for admins to add a new list set
button.repeatedSet.addNew=Screen para magdagdag ng grupo ng listahan
# Button on the "Choose existing" option of the list set screen that opens the question bank so admins can pick an existing list set
button.repeatedSet.chooseExisting=Magdagdag ng grupo ng listahan
# Button on the new list set form that opens the question bank so admins can add the initial question
button.repeatedSet.initialQuestion.add=Magdagdag ng unang tanong
# Screen-reader-only aria-label for the Remove button on the initial question card. {0} is the question's admin identifier.
button.repeatedSet.initialQuestion.removeAriaLabel=Alisin ang unang tanong ng {0}
# Text letting admins know which block represents the group of screens for repeating questions
text.repeatedSet=Grupo ng listahan
# Text letting admins know which block represents the group of screens for nested repeating questions
text.nestedRepeatedSet=Naka-nest na grupo ng listahan
# Description shown beneath the screen name field in the screen editing modal, explaining that the applicant's listed entity appears in the screen name
text.repeatedSet.screenNameDescription=Makikita ng mga aplikante ang nakalistang entidad na isinagot nila sa unang tanong bilang bahagi ng pangalan ng screen. Maaari kang magdagdag ng mas marami pang teksto sa unang kahon sa ibaba upang magbigay ng karagdagang konteksto. Halimbawa, kung ang unang tanong ay humihingi ng mga miyembro ng sambahayan at ang aplikante ay naglista ng "Jennifer," ang pangalan ng screen ay maaaring: "Jennifer - Kaugnay na Impormasyon".
#An additional description explaining what the add question button does
text.repeatedSet.addQuestionDescription=Hinihiling ng isang grupo ng listahan sa mga aplikante na magdagdag ng mga item o tao sa isang listahan.
# First paragraph of the information shown to admins when they are adding a question to a repeated screen.
text.repeatedQuestions.description=Magdagdag ng mga tanong na gusto mong sagutin ng mga aplikante tungkol sa bawat item o taong inililista nila.
# Second paragraph of the information shown to admins when they are adding a question to a repeated screen, explaining that choosing an existing question saves a copy of it
text.repeatedQuestions.copyDescription=Kung pipili ka ng isang umiiral na tanong mula sa imbakan ng mga tanong, ise-save ng sistema ang isang kopya para sa grupo ng listahang ito. Ang orihinal ay mananatiling hindi nagbabago.
# Information shown on the question create and edit form after an admin selects an initial question, explaining that the question will be repeated
text.repeatedQuestion.listSetInformation=Ang tanong na ito ay umuulit para sa bawat item o taong idinaragdag ng isang aplikante. Halimbawa, sinasagot ito ng mga aplikante nang isang beses para sa bawat miyembro ng sambahayan na kanilang inililista.
# Label for the dropdown on the question create and edit form where an admin selects the list set a repeated question belongs to
label.repeatedQuestion.associatedListSet=Kaugnay na grupo ng listahan
# Heading above the list set question in the program block editor
heading.repeatedSet.question=Grupo ng listahan
# Heading shown above repeated questions in the question bank that are already associated with this list set
heading.repeatedSet.previouslyUsed=Dating nang ginamit para sa grupo ng listahan na ito
# Heading for the question bank drawer when an admin adds an existing list set to a list set screen
heading.repeatedSet.questionBank=Magdagdag ng grupo ng listahan
# Heading above the questions section on repeated screens in the admin program screen editor.
heading.repeatedQuestions=Mga inuulit na tanong
# Heading above the questions section on a repeated screen, naming what the applicant lists on the parent list set screen. {0} is that item, and will be a singular noun,for example "household member".
heading.repeatedQuestionsAboutEntity=Mga inuulit na tanong tungkol sa bawat {0}
# Informative text above the listed entity input field to help admins understand what to enter in that field.
description.repeatedSet.listedEntity=Ilagay ang mga item o taong inililista ng aplikante, tulad ng "miyembro ng sambahayan" o "pinagmumulan ng kita."
# Informative text above the admin ID input field telling admins that an ID will be auto-generated based on the wording they entered in the preview field.
description.repeatedSet.adminId=Pupunan namin ang ID na ito batay sa iyong inilagay sa itaas. Mangyaring i-angkop ayon sa kinakailangan.
# An informative description above the question text input field to help admins understand what to enter in that field.
description.repeatedSet.questionText=Ilagay ang teksto na nagpa-prompt sa mga aplikante na idagdag ang bawat item o tao.
# An informative description above the hint text input field to help admins understand what to enter in that field.
description.repeatedSet.hintText=Maglagay ng pahiwatig na tumutulong sa mga aplikante na magpasya kung ano ang idadagdag. Halimbawa, "Huwag isama ang iyong sarili."
#An informative description below the option to create a new list set question
description.repeatedSet.createNewQuestion=Gumawa ng bagong tanong para sa grupo ng listahan mula sa screen na ito. Ise-save namin ito para sa iyo sa imbakan ng mga tanong upang magamit sa hinaharap.
#An informative description below the option to choose an existing question
description.repeatedSet.chooseExistingQuestion=Magdagdag ng isang umiiral na grupo ng listahan mula sa imbakan ng mga tanong.
# A button for admins to add a child screen (sub screen) to a program
button.addRepeatedScreen=Magdagdag ng maliit na pangalawahing screen
# A button for admins to add a nested list set to a program
button.addNestedRepeatedSet=Magdagdag ng naka-nest na grupo ng listahan
# A button for admins to navigate from a parent screen to its first child screen (sub screen)
button.continueToChildScreen=Magpatuloy sa maliit na pangalawahing screen
# A button for admins to add a pre-existing enumerator question to a program
button.addQuestion=Magdagdag ng tanong
# A button on a question card for admins to remove the question from the screen.
button.removeQuestion=Alisin
# A tooltip shown to admins when the delete screen button is disabled
tooltip.deleteScreenDisabled=Ang screen na ito ay hindi maaaring tanggalin  dahil may mga inuulit na screen na nakakabit dito.
# A tooltip shown to admins when the remove question button is disabled for a list set question
tooltip.removeEnumeratorQuestionDisabled=Ang tanong na ito ay hindi maaaring alisin dahil may mga kasunod na tanong na nakakabit dito.

#------------------------------------------------------------------------------#
#  ADMIN PROGRAMS LIST                                                         #
#------------------------------------------------------------------------------#

# Button in the demographic data dialog that downloads the data.
adminProgramsList.demographics.download=Download demographic data (CSV)
# Button that opens the demographic data dialog.
adminProgramsList.demographics.downloadButton=Download demographic data
# Button that opens the form for creating a program.
adminProgramsList.createProgram=Create new program
# Button that opens a dialog for publishing every draft program.
adminProgramsList.publishAllDrafts=Publish all drafts
# Link to the page for importing a program from another CiviForm environment.
adminProgramsList.importProgram=Import existing program
# Describes the order of the programs in the list.
adminProgramsList.sortOrder=Sorting by most recently updated
# Screen reader label of the links that switch between programs in use and disabled programs.
adminProgramsList.statusNav.ariaLabel=Program status
# Screen reader label of the button that closes a dialog.
adminProgramsList.close=Close
# Explanation shown in the demographic data dialog.
adminProgramsList.demographics.description=This will download demographic data for all applications for all programs. Use the filters below to select a date range for the exported data. If you select a large date range or leave it blank, the data could be slow to export.
# Heading above the date range that limits which applications are in the demographic data.
adminProgramsList.demographics.dateRange=Applications submitted
# Label of the field for the start of the date range.
adminProgramsList.demographics.from=Start date
# Label of the field for the end of the date range.
adminProgramsList.demographics.until=End date
# Warning shown before publishing a program. Universal questions are standardized questions recommended for all programs.
adminProgramsList.publish.missingUniversalQuestions=Warning: This program does not use all recommended universal questions.
# Advice shown below the warning about universal questions.
adminProgramsList.publish.universalQuestionsAdvice=We recommend using all universal questions when possible to create consistent reuse of data and question formatting.
# Button that publishes one program.
adminProgramsList.publish.confirm=Publish program
# Heading of the warning shown before publishing every draft program.
adminProgramsList.publishAll.warning.heading=All draft questions in programs will be published.
# Explanation in the warning shown before publishing every draft program.
adminProgramsList.publishAll.warning.description=Due to the nature of shared questions and versioning, all questions and programs will need to be published together.
# Shown when there are no draft programs or no draft questions to publish.
adminProgramsList.publishAll.none=None
# Link to edit a draft program or draft question that is about to be published.
adminProgramsList.publishAll.edit=Edit
# Button that publishes every draft program and question.
adminProgramsList.publishAll.confirm=Publish all draft programs and questions
# Button that closes a dialog without publishing.
adminProgramsList.cancel=Cancel

#------------------------------------------------------------------------------#
#  ADMIN PROGRAM CARD - text for a program in the program lists                #
#------------------------------------------------------------------------------#

# Marks the program that helps applicants find other programs.
adminProgramCard.preScreener=Pre-Screener
# Marks a program that is hosted on another website.
adminProgramCard.externalProgram=External program
# Label preceding the note admins wrote about a program.
adminProgramCard.adminNote=Admin note:
# Label preceding who can see a program.
adminProgramCard.visibilityState=Visibility state:
# Label preceding the categories a program is tagged with.
adminProgramCard.categories=Categories:
# Button in the program header on the edit predicate page that opens the program details form.
adminProgramHeader.editProgramDetails=Edit program details
# Follows the number 1. The full text reads "1 screen, 5 questions".
adminProgramCard.screen=screen,
# Follows a number other than 1. The full text reads "3 screens, 5 questions".
adminProgramCard.screens=screens,
# Follows the number 1. The full text reads "3 screens, 1 question".
adminProgramCard.question=question
# Follows a number other than 1. The full text reads "3 screens, 5 questions".
adminProgramCard.questions=questions
# Marks the published version of a program.
adminProgramCard.active=Active
# Text preceding the date a program was published.
adminProgramCard.publishedOn=Published on
# Marks the unpublished version of a program.
adminProgramCard.draft=Draft
# Text preceding the date a draft program was last edited.
adminProgramCard.editedOn=Edited on
# Shown when a program has been translated into all supported languages.
adminProgramCard.translationComplete=Translation complete
# Shown when a program is missing translations.
adminProgramCard.translationIncomplete=Translation incomplete
# Screen reader label of the button that opens a menu of actions for a program.
adminProgramCard.moreActions=More actions
# Button that copies the link to a program.
adminProgramCard.shareLink=Share link
# Button that opens the forms submitted to the pre-screener.
adminProgramCard.forms=Forms
# Button that opens the applications submitted to a program.
adminProgramCard.applications=Applications

#------------------------------------------------------------------------------#
#  ADMIN APPLICATIONS LIST                                                     #
#------------------------------------------------------------------------------#

# Heading above the date range that filters the list of applications.
adminApplicationsList.filter.dateRange=Applications submitted
# Label of the field for the start of the date range.
adminApplicationsList.filter.from=From
# Label of the field for the end of the date range.
adminApplicationsList.filter.until=Until
# Label of the search field that filters the list of applications.
adminApplicationsList.filter.search=Search by name, email, phone number, or application ID
# Label of the selector that filters applications by status.
adminApplicationsList.filter.status=Application status
# Heading above the options that are not a specific status.
adminApplicationsList.filter.status.general=General
# Option that shows applications with any status.
adminApplicationsList.filter.status.any=Any application status
# Option that shows applications that have no status.
adminApplicationsList.filter.status.none=Only applications without a status
# Heading above the specific statuses.
adminApplicationsList.filter.status.specific=Application statuses
# Button that applies the filters.
adminApplicationsList.filter.apply=Filter
# Link that removes the filters.
adminApplicationsList.filter.clear=Clear
# Button that opens the dialog for downloading applications.
adminApplicationsList.download.open=Download
# Screen reader label of the selector for the status to give the selected applications.
adminApplicationsList.bulkStatus.label=New status
# Label of the checkbox that emails applicants about their new status.
adminApplicationsList.bulkStatus.sendNotification=Send notification
# Button that changes the status of the selected applications.
adminApplicationsList.bulkStatus.submit=Status change
# Heading of the message shown after changing the status of the selected applications.
adminApplicationsList.bulkStatus.result=Status Update
# Screen reader label of the checkbox that selects every application.
adminApplicationsList.table.selectAll=Select all applications
# Column header for the name of the applicant.
adminApplicationsList.table.name=Name
# Column header for whether the applicant is eligible.
adminApplicationsList.table.eligibility=Eligibility
# Column header for the status of the application.
adminApplicationsList.table.status=Status
# Column header for the date the application was submitted.
adminApplicationsList.table.submissionDate=Submission date
# Column header for the email address of whoever submitted the application.
adminApplicationsList.table.submittedBy=Submitted by
# Screen reader label of the checkbox that selects one application. {0} is the name of the applicant and the application ID.
adminApplicationsList.table.select=Select {0}
# Shown when the applicant meets the eligibility requirements.
adminApplicationsList.table.eligible=Meets eligibility
# Shown when the applicant does not meet the eligibility requirements.
adminApplicationsList.table.notEligible=Doesn''t meet eligibility
# Heading of the dialog for downloading applications.
adminApplicationsList.download.heading=Download application data
# Screen reader heading above the options for which applications to download.
adminApplicationsList.download.choose=Applications to download
# Option that downloads only the applications that match the filters.
adminApplicationsList.download.currentResults=Current results
# Option that downloads every application.
adminApplicationsList.download.all=All data
# Button that downloads applications as a CSV file.
adminApplicationsList.download.csv=Download CSV
# Button that downloads applications as a JSON file.
adminApplicationsList.download.json=Download JSON
# Screen reader label of the button that closes a dialog.
adminApplicationsList.close=Close

#------------------------------------------------------------------------------#
#  ADMIN APPLICATION - text for viewing one submitted application              #
#------------------------------------------------------------------------------#

# Link back to the list of applications.
adminApplication.back=Back
# Heading with the program the application is for. {0} is the name of the program.
adminApplication.program=Program: {0}
# Label of the selector for the status of the application.
adminApplication.status=Status:
# Placeholder of the selector for the status of the application.
adminApplication.status.placeholder=Choose an option:
# Button that opens the note about the application, and the heading of the dialog it opens.
adminApplication.note.edit=Edit note
# Button that opens a dialog for writing a note about the application.
adminApplication.note.add=Add note
# Button that downloads the application as a PDF file.
adminApplication.exportPdf=Export to PDF
# Shown instead of the date the application was submitted when the date is unknown.
adminApplication.noSubmitTime=Application submitted without submission time marked.
# Heading of the dialog that confirms a status change.
adminApplication.statusChange.heading=Change the status of this application?
# When the applicant answered a question. {0} is a date.
adminApplication.answeredOn=Answered on {0}
# Shown when an answer meets the eligibility requirements.
adminApplication.eligible=Meets eligibility
# Shown when an answer does not meet the eligibility requirements.
adminApplication.notEligible=Doesn''t meet eligibility
# Screen reader label of the field for the note about the application.
adminApplication.note.label=Note
# Button that closes a dialog without saving.
adminApplication.cancel=Cancel
# Button that saves the note about the application.
adminApplication.note.save=Save
# Screen reader label of the button that closes a dialog.
adminApplication.close=Close
# Label preceding the old and new status of the application.
adminApplication.statusChange.label=Status Change:
# Follows the new status of the application.
adminApplication.statusChange.visible=(visible to applicant)
# Label preceding the name of the applicant.
adminApplication.statusChange.applicant=Applicant:
# Label preceding the name of the program.
adminApplication.statusChange.program=Program:
# Follows the name of the applicant.
adminApplication.statusChange.noEmailContent=will not receive an email because there is no email content set for this status. Connect with your CiviForm Admin to add an email to this status.
# Follows the name of the applicant.
adminApplication.statusChange.noApplicantEmail=will not receive an email for this change since they have not provided an email address.
# Label of a checkbox, as text before the name of the applicant. The full text reads "Notify (applicant) of this change at (email address)".
adminApplication.statusChange.notify.beforeName=Notify
# Label of a checkbox, as text between the name and email address of the applicant. The full text reads "Notify (applicant) of this change at (email address)".
adminApplication.statusChange.notify.beforeEmail=of this change at
# Button that confirms a status change.
adminApplication.statusChange.confirm=Confirm

#------------------------------------------------------------------------------#
#  ADMIN PROGRAM STATUSES                                                      #
#------------------------------------------------------------------------------#

# Heading of the page for managing the statuses applications to a program can have.
adminProgramStatuses.heading=Manage application status
# Button that opens the translations of the program.
adminProgramStatuses.manageTranslations=Manage translations
# Button that opens the dialog for creating a status, and the heading of that dialog.
adminProgramStatuses.create=Create a new status
# Number of statuses when there is exactly one.
adminProgramStatuses.oneResult=1 result
# Number of statuses when there is not exactly one. {0} is a number.
adminProgramStatuses.results={0} results
# Shown when the program has no statuses.
adminProgramStatuses.none=No statuses have been created yet
# Marks a status that emails applicants when they are given it.
adminProgramStatuses.emailAdded=Applicant notification email added
# Marks the status new applications are given.
adminProgramStatuses.defaultStatus=Default status
# Button that deletes a status.
adminProgramStatuses.delete=Delete
# Button that opens the dialog for editing a status.
adminProgramStatuses.edit=Edit
# Heading of the dialog for editing a status.
adminProgramStatuses.edit.heading=Edit this status
# Part of a sentence asking to confirm a change of the default status. It is followed by the new default status. {0} is the old default status.
adminProgramStatuses.defaultChange.from=from {0} to
# Part of a sentence asking to confirm the default status when there was none before. It is followed by the new default status.
adminProgramStatuses.defaultChange.to=to
# Warning shown when editing a status that emails applicants.
adminProgramStatuses.emailDeletionWarning=Please be aware that clearing the email body will also clear any associated translations
# Label of the checkbox that gives new applications this status.
adminProgramStatuses.setDefault=Set as default status
# Button that saves a status.
adminProgramStatuses.confirm=Confirm
# Screen reader label of the button that closes a dialog.
adminProgramStatuses.close=Close
# Heading of the dialog that confirms deleting a status.
adminProgramStatuses.delete.heading=Delete this status
# Warning shown before deleting a status.
adminProgramStatuses.delete.warning=Warning: This will also remove any translated content for the status and email body.
# Label of the field for the name of a status.
adminProgramStatuses.name=Status name
# Label of the field for the email applicants get when they are given a status.
adminProgramStatuses.emailBody=Email the applicant about the status change

#------------------------------------------------------------------------------#
#  ADMIN PROGRAM TRANSLATIONS                                                  #
#------------------------------------------------------------------------------#

# Instructions at the top of the program translations page.
adminProgramTranslations.instructions=Enter text in the language(s) you want to translate to
# Screen reader label of the links that switch which language is being translated.
adminProgramTranslations.languageNav.ariaLabel=Translation language
# Heading above the program text that can be translated.
adminProgramTranslations.details.heading=Applicant-visible program details
# Link to edit the original English text.
adminProgramTranslations.editDefault=(edit default)
# Label of the field for the translated name of the program.
adminProgramTranslations.details.name=Program name
# Label of the field for the translated description of the program.
adminProgramTranslations.details.description=Program description
# Label of the field for the translated message shown after applying to the program.
adminProgramTranslations.details.confirmationMessage=Custom confirmation screen message
# Label of the field for the translated description of the program image.
adminProgramTranslations.details.imageDescription=Program image description
# Label of the field for the translated short description of the program.
adminProgramTranslations.details.shortDescription=Short program description
# Heading above one step of how to apply. {0} is the number of the step.
adminProgramTranslations.step.heading=Application step {0}
# Label of the field for the translated title of a step.
adminProgramTranslations.step.title=Title
# Label of the field for the translated description of a step.
adminProgramTranslations.step.description=Description
# Heading above one application status. {0} is the name of the status.
adminProgramTranslations.status.heading=Application status: {0}
# Label of the field for the translated name of a status.
adminProgramTranslations.status.name=Status name
# Label of the field for the translated email applicants get when they are given a status.
adminProgramTranslations.status.email=Email content
# Heading above one screen of the application. {0} is the number of the screen.
adminProgramTranslations.screen.heading=Screen {0}
# Label of the field for the translated name of a screen.
adminProgramTranslations.screen.name=Screen name
# Label of the field for the translated description of a screen.
adminProgramTranslations.screen.description=Screen description
# Label of the field for the translated message shown to applicants who are not eligible because of their answers on a screen.
adminProgramTranslations.screen.eligibilityMessage=Screen eligibility message
# Button that saves the translations. {0} is the name of a language.
adminProgramTranslations.save=Save {0} updates
# Label above the original English text of a field being translated.
adminProgramTranslations.englishText=English text:

#------------------------------------------------------------------------------#
#  ADMIN PROGRAM FORM - text for creating and editing programs                 #
#------------------------------------------------------------------------------#

# Note at the top of the program form. {0} is a red asterisk.
adminProgramForm.requiredFieldsNote=Note: Fields marked with a {0} are required.
# Heading above the main settings of the program.
adminProgramForm.setup.heading=Program setup
# Label of the field for the name of the program.
adminProgramForm.name=Program name
# Label of the field for the short description of the program.
adminProgramForm.shortDescription=Short description of this program for the public. Maximum 100 characters.
# Label of the field for the unique identifier of a new program.
adminProgramForm.slug.new=Create a program slug. This slug can only contain lowercase letters, numbers, and dashes. It will be used in the program''s applicant-facing URL (except for external programs), and it can''t be changed later.
# Label of the unique identifier of a program hosted on another website.
adminProgramForm.slug.external=The program ID. This ID can''t be changed.
# Label of the URL of the program.
adminProgramForm.slug.url=The URL for this program. This URL can''t be changed
# Label of the field for a note about the program that only admins see.
adminProgramForm.adminNote=Program note for administrative use only
# Heading above the types a program can have.
adminProgramForm.type.heading=Program type
# Option for a program applicants apply to in CiviForm.
adminProgramForm.type.default=CiviForm program
# Explanation of the CiviForm program option.
adminProgramForm.type.default.description=This program''s informational card will open program details on the CiviForm website.
# Option for a program that is hosted on another website.
adminProgramForm.type.external=External program
# Explanation of the external program option.
adminProgramForm.type.external.description=This program''s informational card will open program details on an external website.
# Option for the program that helps applicants find other programs.
adminProgramForm.type.preScreener=Pre-screener
# Explanation of the pre-screener option.
adminProgramForm.type.preScreener.description=This program informational card will always appear at the top of the Programs and Services page. Only one program can be a screener.
# Heading above the options for whether applicants who are not eligible can apply.
adminProgramForm.eligibility.heading=Program eligibility gating
# Option that stops applicants who are not eligible from applying.
adminProgramForm.eligibility.gating=Only allow residents to submit applications if they meet all eligibility requirements
# Option that lets applicants who are not eligible apply.
adminProgramForm.eligibility.notGating=Allow residents to submit applications even if they don''t meet eligibility requirements
# Heading above the setting that scores applications based on their answers.
adminProgramForm.scoring.heading=Application scoring - apply answer option scores to submitted applications
# Label of the checkbox that scores applications based on their answers.
adminProgramForm.scoring.enable=Enable application scoring
# Heading above the categories a program can be tagged with.
adminProgramForm.categories.heading=Tag this program with 1 or more categories to make it easier to find
# Heading above the options for who can see the program.
adminProgramForm.visibility.heading=Program visibility
# Option that shows the program to everyone.
adminProgramForm.visibility.public=Publicly visible
# Option that leaves the program out of the list applicants see.
adminProgramForm.visibility.hidden=Hide from applicants. Only individuals with the unique program link can access this program
# Option that shows the program only to trusted intermediaries, who apply on behalf of clients.
adminProgramForm.visibility.tiOnly=Trusted intermediaries only
# Option that shows the program only to trusted intermediaries the admin selects.
adminProgramForm.visibility.selectedTi=Visible to selected trusted intermediaries only
# Option that turns off the program.
adminProgramForm.visibility.disabled=Disabled
# Label of the field for the URL of a program hosted on another website.
adminProgramForm.externalLink=Link to program website
# Heading above the email notification setting.
adminProgramForm.notifications.heading=Email notifications
# Label of the checkbox that emails program admins about new applications.
adminProgramForm.notifications.allSubmissions=Send Program Admins an email notification every time an application is submitted
# Heading above the setting that requires applicants to log in.
adminProgramForm.loginOnly.heading=Login only applications
# Label of the checkbox that requires applicants to log in.
adminProgramForm.loginOnly.require=Require applicants to log in to apply to this program
# Heading above the long description of the program.
adminProgramForm.overview.heading=Program overview
# Label of the field for the long description of the program.
adminProgramForm.overview.description=Long program description
# Heading above the steps that tell applicants how to apply.
adminProgramForm.steps.heading=How to apply
# Label of the field for the title of a step. {0} is the number of the step.
adminProgramForm.steps.title=Step {0} title
# Label of the field for the description of a step. {0} is the number of the step.
adminProgramForm.steps.description=Step {0} description
# Heading above the message shown after an application is submitted.
adminProgramForm.confirmation.heading=Confirmation message
# Heading above a preview of the confirmation message.
adminProgramForm.confirmation.preview=Current confirmation message preview:
# Label of the field for the confirmation message.
adminProgramForm.confirmation.message=A custom message that will be shown on the confirmation page after an application has been submitted. You can use this message to explain next steps of the application process and/or highlight other programs to apply for.
# Button that saves a new program and goes to the next step of creating it.
adminProgramForm.saveAndContinue=Save and continue to next step
# Button that saves changes to the program.
adminProgramForm.save=Save
# Link to the questions in the program. It is followed by an arrow.
adminProgramForm.manageQuestions=Manage questions
# Heading of the dialog shown when another program is already the pre-screener.
adminProgramForm.preScreenerChange.heading=Confirm pre-screener change?
# Text before the name of the current pre-screener. The full text reads "The pre-screener will be updated from (program) to the current program."
adminProgramForm.preScreenerChange.beforeName=The pre-screener will be updated from
# Text after the name of the current pre-screener. The full text reads "The pre-screener will be updated from (program) to the current program."
adminProgramForm.preScreenerChange.afterName=to the current program.
# Question asked before changing which program is the pre-screener.
adminProgramForm.preScreenerChange.question=Would you like to confirm the change?
# Button that confirms changing which program is the pre-screener.
adminProgramForm.preScreenerChange.confirm=Confirm
# Screen reader label of the button that closes a dialog.
adminProgramForm.close=Close

#------------------------------------------------------------------------------#
#  ADMIN PROGRAM ADMINS - text for managing who administers a program          #
#------------------------------------------------------------------------------#

# Link back to the list of programs.
adminProgramAdmins.back=Back
# Heading of the page for managing who administers a program. {0} is the name of the program.
adminProgramAdmins.heading=Manage admins for program: {0}
# Label of the field for the email address of an admin to add to the program.
adminProgramAdmins.add.email=Admin email address (Email address is case-sensitive)
# Button that adds an admin to the program.
adminProgramAdmins.add.submit=Add
# Heading above the list of admins of the program.
adminProgramAdmins.existing.heading=Existing admins
# Column header for the email address of an admin.
adminProgramAdmins.existing.email=Admin email
# Column header for the button that removes an admin.
adminProgramAdmins.existing.actions=Actions
# Button that removes an admin from the program.
adminProgramAdmins.existing.delete=Delete

#------------------------------------------------------------------------------#
#  ADMIN PROGRAM EXPORT                                                        #
#------------------------------------------------------------------------------#

# Link back to the list of programs.
adminProgramExport.back=Back to all programs
# Heading of the page for exporting a program to another CiviForm environment.
adminProgramExport.heading=Export a program
# Instructions for exporting a program.
adminProgramExport.description=To export a program, either copy the JSON file content or download the JSON file to your local device.
# Heading above the exported program. {0} is the name of the program.
adminProgramExport.json.heading=JSON export for {0}
# Button that copies the exported program.
adminProgramExport.json.copy=Copy JSON
# Button that downloads the exported program.
adminProgramExport.json.download=Download JSON
# Screen reader label of the field that contains the exported program.
adminProgramExport.json.label=Program JSON

#------------------------------------------------------------------------------#
#  ADMIN PROGRAM IMPORT                                                        #
#------------------------------------------------------------------------------#

# Link back to the list of programs.
adminProgramImport.back=Back to all programs
# Heading of the page for importing a program from another CiviForm environment.
adminProgramImport.heading=Import an existing program
# Explanation of importing a program.
adminProgramImport.description=Import a program that exists in another environment into this environment.
# Heading above the steps for importing a program.
adminProgramImport.steps.heading=How to import a program
# Title of a step for importing a program.
adminProgramImport.steps.export.heading=Export your program from your other environment
# Description of a step for importing a program.
adminProgramImport.steps.export.description=Find your program and choose the "Export program" option from the overflow menu. Then either copy or download the JSON code.
# Title of a step for importing a program.
adminProgramImport.steps.paste.heading=Paste the JSON code in the field below
# Description of a step for importing a program.
adminProgramImport.steps.paste.description=Locate the JSON code in your browser or on your local device. Copy and paste the code into the field below.
# Title of a step for importing a program.
adminProgramImport.steps.preview.heading=Preview program before saving
# Description of a step for importing a program.
adminProgramImport.steps.preview.description=Review your program information, name and questions, for any errors. If something looks out of place, you can delete and start the process over.
# Title of a step for importing a program.
adminProgramImport.steps.save.heading=Save your program
# Description of a step for importing a program.
adminProgramImport.steps.save.description=Click Save to save the program to this environment. You should now be able to view the program in your program list.
# Heading above the form for importing a program.
adminProgramImport.json.heading=Program import
# Instructions above the form for importing a program.
adminProgramImport.json.instructions=To import a program, copy the JSON file content and paste into the box below.
# Note about the largest program that can be imported.
adminProgramImport.json.sizeNote=Note: Programs larger than 256,000 characters will cause an error. If you need to import a larger program, please contact the engineering team.
# Screen reader label of the field for the program to import.
adminProgramImport.json.label=Program JSON
# Placeholder of the field for the program to import.
adminProgramImport.json.placeholder=Paste the JSON file contents into this box.
# Button that shows a preview of the program to import.
adminProgramImport.json.preview=Preview program
# Button that restarts importing a program after an error.
adminProgramImport.tryAgain=Try again
# Heading above the preview of the program to import.
adminProgramImport.preview.heading=Program preview
# Instructions above the preview of the program to import.
adminProgramImport.preview.review=Please review the program name and details before saving.
# Unique name of the program to import. {0} is the name.
adminProgramImport.preview.adminName=Admin name: {0}
# Heading above options for all questions that already exist in this environment.
adminProgramImport.duplicates.all.heading=How do you want to handle all duplicate questions?
# Explanation of the options for all questions that already exist in this environment.
adminProgramImport.duplicates.all.description=Selecting an option for any individual question will override this selection
# Option to choose what to do with each question that already exists.
adminProgramImport.duplicates.all.decideForEach=Decide for each duplicate question individually
# Option to use the questions that already exist.
adminProgramImport.duplicates.all.useExisting=Use the existing questions
# Option to create copies of the questions that already exist.
adminProgramImport.duplicates.all.createDuplicates=Create new duplicate questions
# Option to replace the questions that already exist.
adminProgramImport.duplicates.all.overwrite=Overwrite all instances of the existing questions
# Button that saves the imported program.
adminProgramImport.preview.save=Save
# Button that discards the preview and restarts importing a program.
adminProgramImport.preview.startOver=Delete and start over
# Marks a question that already exists in this environment.
adminProgramImport.question.duplicate=Duplicate Question
# Marks a question that does not exist in this environment yet.
adminProgramImport.question.new=New Question
# Unique name of a question. {0} is the name.
adminProgramImport.question.adminId=Admin ID: {0}
# Follows an answer option. {0} is the number of points the option is worth.
adminProgramImport.question.score=(Score: {0})
# Heading above options for one question that already exists in this environment.
adminProgramImport.duplicates.one.heading=How do you want to handle this duplicate question?
# Note shown for an enumerator, a question that asks applicants to list entities such as household members.
adminProgramImport.duplicates.one.repeatedAlsoDuplicated=Duplicate repeated questions of this enumerator will also be set to ''Create a new duplicate question.''
# Note shown for a question that is repeated for each entity listed in an enumerator.
adminProgramImport.duplicates.one.optionsDisabled=Some options are disabled because the associated enumerator is set to ''Create a new duplicate question.''
# Option as text before the "existing question" link.
adminProgramImport.duplicates.one.useExisting.beforeLink=Use the
# Option to create a copy of a question that already exists.
adminProgramImport.duplicates.one.createDuplicate=Create a new duplicate question
# Option as text before the "existing question" link.
adminProgramImport.duplicates.one.overwrite.beforeLink=Overwrite all instances of the
# Visible text of the link to a question that already exists.
adminProgramImport.duplicates.one.linkText=existing question
# Heading shown after a program is imported.
adminProgramImport.saved.heading=Your program has been successfully imported
# Message shown after a program is imported. {0} is the name of the program.
adminProgramImport.saved.description={0} and its questions have been imported to your program dashboard. To view it, visit the program dashboard.
# Button that opens the imported program.
adminProgramImport.saved.viewProgram=View program
# Button that restarts the import page for another program.
adminProgramImport.saved.importAnother=Import another program

#------------------------------------------------------------------------------#
#  ADMIN REPORTING                                                             #
#------------------------------------------------------------------------------#

# Caption for the table showing submissions by program. CiviForm admins see every program; program admins see only the programs they administer.
caption.submissionsByProgram.v2=Submissions by program
# Column header for program name
content.program=Programa
# Column header for number of submissions
content.submissions=Mga isinumite
# Column header for 25th percentile time to complete
content.timeToCompleteP25=Oras upang kumpletuhin (p25)
# Column header for median (50th percentile) time to complete
content.medianTimeToComplete=Median na oras upang kumpletuhin
# Column header for 75th percentile time to complete
content.timeToCompleteP75=Oras upang kumpletuhin (p75)
# Column header for 99th percentile time to complete
content.timeToCompleteP99=Oras upang kumpletuhin (p99)
# Text on button to download CSV file
button.downloadCsv=I-download ang CSV
# Caption for the table showing submissions by month, totaled across the programs the admin can see. CiviForm admins see every program; program admins see only the programs they administer.
caption.submissionsByMonth.v2=Submissions by month
# Column header for month
content.month=Buwan
# Heading above the numbered notes that explain the time to complete columns in a reporting table
heading.reportingNotes=Notes
# Screen reader label for a numbered link in a reporting table column header that jumps to the matching note below the table. {0} is the note number.
link.ariaLabel.reportingNote=Note {0}
# Note explaining the 25th percentile time to complete column in a reporting table
content.reportingNoteP25=The fastest 25 percent of applicants finished in this time or less.
# Note explaining the median time to complete column in a reporting table
content.reportingNoteMedian=Half of all applicants finished in this time or less.
# Note explaining the 75th percentile time to complete column in a reporting table
content.reportingNoteP75=Most applicants (75 percent) finished in this time or less.
# Note explaining the 99th percentile time to complete column in a reporting table
content.reportingNoteP99=Almost all applicants (99 percent) finished in this time or less.

# Heading for the reporting table of completion times for each program.
adminReporting.byProgram.heading=Completion time by program (all time)
# Heading for the reporting table of completion times for each month, totaled across the programs the admin can see. CiviForm admins see every program; program admins see only the programs they administer.
adminReporting.byMonth.heading=Completion time by month
# Subheading below the program name on a single program's reporting page.
adminReporting.program.subheading=Completion time by month
# Reporting table column header for the number of submitted applications.
adminReporting.column.totalSubmissions=Total submissions
# Reporting table column header for the 25th percentile time to complete an application.
adminReporting.column.p25=25th percentile
# Reporting table column header for the 50th percentile (median) time to complete an application.
adminReporting.column.p50=50th percentile (Median)
# Reporting table column header for the 75th percentile time to complete an application.
adminReporting.column.p75=75th percentile
# Reporting table column header for the 99th percentile time to complete an application.
adminReporting.column.p99=99th percentile
# Screen reader label for the link from a reporting note back to its column header. {0} is the note number.
adminReporting.noteBackLink.ariaLabel=Back to reference {0}

#------------------------------------------------------------------------------#
#  ADMIN REPORTING PROGRAM                                                     #
#------------------------------------------------------------------------------#

# Heading for the program reporting page
reportingProgram.heading={0} (na) nag-uulat
# Info text about data delay
reportingProgram.dataDelay=Ang datos ay maaaring hanggang isang oras na maantala.
# Caption for the table showing submissions by month for a program
reportingProgram.caption.submissionsByMonth=Mga isinumite ayon sa buwan
# Column header for month
reportingProgram.month=Buwan
# Column header for submissions
reportingProgram.submissions=Mga isinumite
# Column header for 25th percentile time to complete
reportingProgram.timeToCompleteP25=Oras upang kumpletuhin (p25)
# Column header for median (50th percentile) time to complete
reportingProgram.medianTimeToComplete=Median na oras upang kumpletuhin
# Column header for 75th percentile time to complete
reportingProgram.timeToCompleteP75=Oras upang kumpletuhin (p75)
# Column header for 99th percentile time to complete
reportingProgram.timeToCompleteP99=Oras upang kumpletuhin (p99)
# Text on button to download CSV file
reportingProgram.downloadCsv=I-download ang CSV

#------------------------------------------------------------------------------#
#  ADMIN API DOCS                                                              #
#------------------------------------------------------------------------------#

# Admin API Docs page title
adminApiDocs.pageTitle=Dokumentasyon ng API

# Aria label for the nav that switches between API docs sub-pages.
adminApiDocs.tabs.ariaLabel=Mga seksyon ng dokumentasyon ng API
# Tab label for the main API docs page.
adminApiDocs.tabs.docs=Mga dokumento
# Tab label for the schema viewer page.
adminApiDocs.tabs.schema=Tagatingin ng schema

# Intro paragraph as text before the external-docs link.
adminApiDocs.intro.beforeLink=Kasama sa pahinang ito ang partikular sa programa na Dokumentasyon ng API para sa mga Aktibo at Draft na programa. Ang detalyadong dokumentasyon tungkol sa pagpapatunay, pahinasyon, at mga posibleng value ng bawat field ay nasa
# Visible text of the external-docs link in the intro paragraph.
adminApiDocs.intro.linkText=docs.civiform.us/it-manual/api
# Intro paragraph as text after the external-docs link.
adminApiDocs.intro.afterLink=.\n

# Heading on the collapsible "How does this work?" accordion.
adminApiDocs.accordion.heading=Paano ito gumagana?
# First paragraph inside the accordion.
adminApiDocs.accordion.paragraph1=Ang preview ng sagot ng API ay halimbawa ng kung ano ang maaaring hitsura ng sagot ng API para sa isang partikular na programa. Ang lahat ng datos ay peke. Ang mga tanong na iisa-ang-pipiliing-sagot at maraming-pipiliing-sagot ay may mga halimbawang sagot na pinili mula sa mga magagamit na sagot.
# Second paragraph inside the accordion as text before the shareable link.
adminApiDocs.accordion.paragraph2.beforeLink=Maaari mong i-share ang link na ito,
# Second paragraph inside the accordion as text after the shareable link.
adminApiDocs.accordion.paragraph2.afterLink=, sa sinumang kailangang makakita ng mga dokumento ng API. Maaaring i-access ito nang hindi nagla-log in, kaya hindi nila kailangang maging CiviForm Admin o Program Admin upang makita ang pahinang ito.

# Label for the program selector.
adminApiDocs.selectProgram=Pumili ng programa:
# Label for the program-version selector.
adminApiDocs.selectVersion=Pumili ng bersyon:
# Option label for the active version of a program.
adminApiDocs.version.active=Aktibo
# Option label for the draft version of a program.
adminApiDocs.version.draft=Draft

# Message shown when the requested program + version combination does not exist.
adminApiDocs.notFound=Walang nakitang mga programa. Mangyaring gumawa at mag-publish ng programa bago mag-access ng mga dokumento ng API.
# Heading for the list of questions on the selected program.
adminApiDocs.questions=Mga Tanong
# Label for a question's admin name
adminApiDocs.adminName=Pangalan ng Admin
# Label for a question's type (text, number, etc.).
adminApiDocs.type=Uri
# Label for a question's display text.
adminApiDocs.text=Teksto
# Label for a multi-option question's answer options.
adminApiDocs.options=Mga Opsyon
# Label preceding the list of a question's currently-available options.
adminApiDocs.currentOptions=Mga kasalukuyang opsyon:
# Label preceding the list of every option the question has ever had.
adminApiDocs.allOptions=Lahat ng posibleng opsyon:
# Heading above the JSON preview of the API response.
adminApiDocs.responsePreview=Preview ng tugon ng API

#------------------------------------------------------------------------------#
#  ADMIN SCHEMA VIEWER                                                         #
#------------------------------------------------------------------------------#

# Admin API Docs page title
adminSchemaViewer.pageTitle=Tagatingin ng schema ng API
# First intro paragraph on the OpenAPI schema viewer page.
adminSchemaViewer.intro1=Ang pahinang ito ay nagpapakita ng biswalisasyon ng OpenAPI Schema. Parehong magagamit ang bersyon 2 (dating Swagger 2) at bersyon 3.
# Second intro paragraph on the OpenAPI schema viewer page.
adminSchemaViewer.intro2=Inirerekomenda namin ang paggamit lang ng bersyon 3 maliban kung may partikular na pangangailangan para sa mas lumang format.
# Label for the program selector on the schema viewer page.
adminSchemaViewer.selectProgram=Programa:
# Label for the program-status selector on the schema viewer page.
adminSchemaViewer.selectStatus=Katayuan:
# Label for the OpenAPI version selector on the schema viewer page.
adminSchemaViewer.selectVersion=Bersyon ng OpenAPI:
# Error generating OpenAPI YAML
adminSchemaViewer.yamlError=Hindi mabuo ang bersyon ng OpenAPI na ''{0}'' para sa programang ''{1}'' sa yugtong ''{2}''.

#------------------------------------------------------------------------------#
#  ADMIN API KEYS                                                              #
#------------------------------------------------------------------------------#

# Button on the API keys list page that opens the form for creating an API key.
adminApiKeys.index.newKey=New API key
# Screen reader label for the links that filter the API keys list by active, retired, or expired.
adminApiKeys.index.statusNav.ariaLabel=API key status
# Message shown when the API keys list is empty. {0} is the lowercase status being viewed, such as "active".
adminApiKeys.index.noKeysFound=No {0} API keys found.
# Label shown before the ID of an API key.
adminApiKeys.card.id=ID:
# Label shown before the IP subnets allowed to use an API key.
adminApiKeys.card.allowedSubnets=Allowed subnets:
# Label shown before the date an API key expires.
adminApiKeys.card.expiresOn=Expires on:
# When an API key was created. {0} is a date.
adminApiKeys.card.created=Created {0}
# Who created an API key. {0} identifies the admin who created it.
adminApiKeys.card.createdBy=Created by {0}
# The IP address that last used an API key. {0} is an IP address, or "N/A" if the key has not been used.
adminApiKeys.card.lastUsedBy=Last used by {0}
# How many times an API key has been used. {0} is a number.
adminApiKeys.card.callCount=Call count: {0}
# When an API key was retired. {0} is a date.
adminApiKeys.card.retired=Retired {0}
# Column header for the name of a program an API key can access.
adminApiKeys.card.programName=Program name
# Column header for the URL-friendly identifier of a program an API key can access.
adminApiKeys.card.programSlug=Program slug
# Column header for the type of access an API key has to a program.
adminApiKeys.card.permission=Permission
# Button that permanently disables an API key.
adminApiKeys.card.retireKey=Retire key
# Message shown instead of the new API key form when there are no published programs.
adminApiKeys.new.noPrograms=You must create and publish a program before creating an API Key.
# Heading for the name section of the new API key form.
adminApiKeys.new.name.heading=Name
# Description of the name section of the new API key form.
adminApiKeys.new.name.description=A human-readable name for identifying this API key in the UI.
# Label for the name field on the new API key form.
adminApiKeys.new.name.label=API key name
# Heading for the expiration section of the new API key form.
adminApiKeys.new.expiration.heading=Expiration date
# Description of the expiration section of the new API key form.
adminApiKeys.new.expiration.description=Specify a date when this API key will no longer be valid. The expiration date may be edited after the API key is created. It is strongly recommended to allow API keys to expire and create new ones to ensure that if a key has been stolen, malicious users will eventually lose access. For highly sensitive data, expiring keys once a week or once a month is recommended. Once a year is acceptable in most situations.
# Label for the expiration date field on the new API key form.
adminApiKeys.new.expiration.label=Expiration date
# Heading for the allowed IP addresses section of the new API key form.
adminApiKeys.new.subnet.heading=Allowed IP addresses
# Description of the allowed IP addresses section as text before the CIDR notation link.
adminApiKeys.new.subnet.description.beforeLink=Specify one or more comma-separated subnets using
# Visible text of the link to an explanation of CIDR notation, a format for writing IP address ranges.
adminApiKeys.new.subnet.description.linkText=CIDR notation
# Description of the allowed IP addresses section as text after the CIDR notation link.
adminApiKeys.new.subnet.description.afterLink=that is allowed to call the API. The subnet may not be edited after the API key is created. A single IP address can be specified with a mask of /32. For example, "8.8.8.8/32" allows only the IP 8.8.8.8 to use the API key. All IP addresses can be allowed, but this is strongly discouraged for security reasons because it would allow any computer connected to the internet to use the key if they obtain it. All IP addresses can be allowed with a value of 0.0.0.0/0, though this is not recommended.
# Label for the allowed subnets field on the new API key form.
adminApiKeys.new.subnet.label=API key subnet
# Heading for the allowed programs section of the new API key form.
adminApiKeys.new.programs.heading=Allowed programs
# Description of the allowed programs section of the new API key form.
adminApiKeys.new.programs.description=Select the programs this key grants read access to.
# Error shown when the new API key form is submitted with no programs selected.
adminApiKeys.new.programs.error=Error: You must select at least one program.
# Button that submits the new API key form.
adminApiKeys.new.save=Save
# Cancel button on the new API key form, returns to the API keys list.
adminApiKeys.new.cancel=Cancel
# Heading on the page that shows the credentials of a newly created API key.
adminApiKeys.credentials.heading=Credentials
# Warning that the credentials of a newly created API key are only shown once.
adminApiKeys.credentials.copyWarning=Please copy your API credentials and store them somewhere secure. This is your only opportunity to copy the secret from CiviForm, if you refresh the page or navigate away you will not be able to recover the secret value and will need to create a new key instead.
# Explanation of the credential formats as text before the API documentation link.
adminApiKeys.credentials.usage.beforeLink=The API credentials are available as both a single token (the "API Secret Token") or a username/password combination, depending on the needs of your API client. See the
# Visible text of the API documentation link on the credentials page.
adminApiKeys.credentials.usage.linkText=API documentation
# Explanation of the credential formats as text after the API documentation link.
adminApiKeys.credentials.usage.afterLink=for details.
# Label preceding the secret token of a newly created API key.
adminApiKeys.credentials.secretToken=API secret token:
# Label preceding the username of a newly created API key.
adminApiKeys.credentials.username=API username:
# Label preceding the password of a newly created API key.
adminApiKeys.credentials.password=API password:

#------------------------------------------------------------------------------#
#  ADMIN SETTINGS                                                              #
#------------------------------------------------------------------------------#

# Heading of the admin settings page.
adminSettings.heading=Settings
# Screen reader label for the side navigation that links to each section of the admin settings page.
adminSettings.sectionsNav.ariaLabel=Settings sections
# Button that saves the admin settings form.
adminSettings.saveChanges=Save changes
# Error shown when the admin settings form could not be saved because of invalid values.
adminSettings.saveError=That update didn''t look quite right. Please fix the errors in the form and try saving again.
# Placeholder shown in a setting field that has no value.
adminSettings.emptyPlaceholder=empty
# Option that turns a setting on.
adminSettings.true=True
# Option that turns a setting off.
adminSettings.false=False
# Note shown under a setting that cannot be edited.
adminSettings.readOnly=Read-only

#------------------------------------------------------------------------------#
#  DEV TOOLS - text for the developer tools page                               #
#------------------------------------------------------------------------------#
# The text on the button to go to the home page from the dev tools page.
devtools.homepage=

# Heading for the seed section of the dev tools page.
devtools.seed.title=
# Description for the seed section of the dev tools page.
devtools.seed.description=
# Button text to seed sample programs and categories.
devtools.seed.programs=
# Button text to seed sample questions.
devtools.seed.questions=
# Button text to clear the entire database (irreversible action).
devtools.seed.clear=

# Heading for the caching section of the dev tools page.
devtools.cache.title=
# Description for the caching section of the dev tools page.
devtools.cache.description=
# Button text to clear the cache.
devtools.cache.clear=

# Heading for the durable jobs section of the dev tools page.
devtools.jobs.title=
# Description for the durable jobs section of the dev tools page.
devtools.jobs.description=
# Label for the dropdown to select a durable job to run.
devtools.jobs.select=
# Button text to run the selected durable job.
devtools.jobs.run=

# Heading for the icons section of the dev tools page.
devtools.icons.title=
# Description for the icons section of the dev tools page.
devtools.icons.description=
# Button text to view all SVG icons.
devtools.icons.view=

# Heading for the Localstack section of the dev tools page.
devtools.localstack.title=
# Description for the Localstack section of the dev tools page.
devtools.localstack.description=
# Button text to view SES emails in Localstack.
devtools.localstack.ses=
# Button text to view the S3 private bucket in Localstack.
devtools.localstack.private=
# Button text to view the S3 public bucket in Localstack.
devtools.localstack.public=

# Heading for the address tools section of the dev tools page.
devtools.address.title=
# Description for the address tools section of the dev tools page.
devtools.address.description=
# Button text to go to the address tools page.
devtools.address.go=

# Heading for the session tools section of the dev tools page.
devtools.session.title=
# Description for the session tools section of the dev tools page.
devtools.session.description=
# Button text to view the current pac4j profile.
devtools.session.pac4j=
# Button text to view the current Play session.
devtools.session.play=

# Heading for the debug tools section of the dev tools page.
devtools.debug.title=Debug Tools
# Description for the debug tools section of the dev tools page.
devtools.debug.description=Debugging aids
# Button text to log blank lines to the server console.
devtools.debug.logBlankLines=Log blank lines to console

#------------------------------------------------------------------------------#
#  DEV ADDRESS CHECKER - text for the developer address tools page             #
#------------------------------------------------------------------------------#

# Link from the address tools page back to the dev tools page.
devtools.addressChecker.back=Back to dev tools
# Heading for the summary of the current address settings.
devtools.addressChecker.settings.heading=Current Address Settings
# Label preceding whether address correction is enabled.
devtools.addressChecker.settings.correction=Address Correction:
# Label preceding whether address validation is enabled.
devtools.addressChecker.settings.validation=Address Validation:
# Shown when an address setting is turned on.
devtools.addressChecker.settings.enabled=Enabled
# Shown when an address setting is turned off.
devtools.addressChecker.settings.disabled=Disabled
# Heading for the list of URLs used to look up address candidates.
devtools.addressChecker.settings.findCandidatesUrls=Find Address Candidates Url(s)
# Heading for the list of URLs used to validate service areas.
devtools.addressChecker.settings.serviceAreaUrls=Service Area Validation Url(s)
# Heading and submit button of the form that looks up corrections for an address.
devtools.addressChecker.correctAddress=Correct Address
# Heading and submit button of the form that checks whether a location is in a service area.
devtools.addressChecker.checkServiceArea=Check Service Area
# Button that clears a form on the address tools page.
devtools.addressChecker.reset=Reset
# Tooltip on the asterisk that marks a required field.
devtools.addressChecker.required=required
# Text preceding the list of reasons an address tool is unavailable.
devtools.addressChecker.likelyReasons=Likely reasons:
# Reason an address tool is unavailable. {0} is the name of a server setting.
devtools.addressChecker.noEndpoints={0} has no endpoints
# Reason an address tool is unavailable. {0} is the name of a server setting.
devtools.addressChecker.notEnabled={0} is not enabled
# Label for the latitude of a location.
devtools.addressChecker.latitude=Latitude/Y
# Label for the longitude of a location.
devtools.addressChecker.longitude=Longitude/X
# Label for the field for the well-known ID, a number identifying the coordinate system of a location.
devtools.addressChecker.wellKnownId=Well Known ID
# Label for the selector of the service area to check.
devtools.addressChecker.validation=Validation
# Hint explaining how the options in the service area selector are written.
devtools.addressChecker.validation.hint=Format: label (attribute=id)
# Screen reader label for the address correction form.
devtools.addressChecker.correction.form.ariaLabel=Find Correction Results
# Label for the first address line.
devtools.addressChecker.correction.address1=Address 1
# Label for the second address line.
devtools.addressChecker.correction.address2=Address 2
# Label for the city of an address.
devtools.addressChecker.correction.city=City
# Label for the state of an address.
devtools.addressChecker.correction.state=State
# Label for the zip code of an address.
devtools.addressChecker.correction.zip=Zip Code
# Heading of the alert shown when the address correction form is unavailable.
devtools.addressChecker.correction.unavailable=Cannot show address correction tool
# Heading for the results of an address correction lookup.
devtools.addressChecker.correction.results.heading=Address Correction Results
# Message shown when an address correction lookup has no results.
devtools.addressChecker.correction.results.none=No results found
# Row header for the well-known ID of an address correction result.
devtools.addressChecker.correction.results.wellKnownId=WellKnownId
# Row header for how closely an address correction result matches the address entered.
devtools.addressChecker.correction.results.score=Score
# Screen reader label for the service area form.
devtools.addressChecker.serviceArea.form.ariaLabel=Search Service Area
# Heading of the alert shown when the service area form is unavailable.
devtools.addressChecker.serviceArea.unavailable=Cannot show service area validation tool
# Heading preceding the result of a service area check.
devtools.addressChecker.serviceArea.results.heading=Validation Result:
# Heading for the table of service area results.
devtools.addressChecker.serviceArea.results.details=Result Details
# Column header for the ID of a service area.
devtools.addressChecker.serviceArea.results.id=ServiceAreaId
# Column header for whether a location is in a service area. This is a status, not a US state.
devtools.addressChecker.serviceArea.results.state=State
