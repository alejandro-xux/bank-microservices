@ignore
Feature: Saldo de una cuenta de ledger-service en céntimos, por el gateway (BANK-121)

  Scenario:
    Given url gateway + '/api/ledger/accounts/' + accountId
    And header Authorization = token
    When method get
    Then status 200
    * def cents = Math.round(parseFloat(response.balance) * 100)
