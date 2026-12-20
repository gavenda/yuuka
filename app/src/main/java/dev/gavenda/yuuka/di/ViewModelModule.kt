package dev.gavenda.yuuka.di

import dev.gavenda.yuuka.ui.accounts.AccountsViewModel
import dev.gavenda.yuuka.ui.accounttypes.AccountTypesViewModel
import dev.gavenda.yuuka.ui.budget.BudgetViewModel
import dev.gavenda.yuuka.ui.categories.CategoriesViewModel
import dev.gavenda.yuuka.ui.dashboard.DashboardViewModel
import dev.gavenda.yuuka.ui.investments.InvestmentsViewModel
import dev.gavenda.yuuka.ui.rewards.RewardsViewModel
import dev.gavenda.yuuka.ui.savethechange.SaveTheChangeViewModel
import dev.gavenda.yuuka.ui.settings.SettingsViewModel
import dev.gavenda.yuuka.ui.subscriptions.SubscriptionsViewModel
import dev.gavenda.yuuka.ui.tags.TagsViewModel
import dev.gavenda.yuuka.ui.transactions.TransactionsViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val viewModelModule = module {
    viewModelOf(::DashboardViewModel)
    viewModelOf(::TransactionsViewModel)
    viewModelOf(::BudgetViewModel)
    viewModelOf(::AccountsViewModel)
    viewModelOf(::AccountTypesViewModel)
    viewModelOf(::CategoriesViewModel)
    viewModelOf(::TagsViewModel)
    viewModelOf(::SettingsViewModel)
    viewModelOf(::SaveTheChangeViewModel)
    viewModelOf(::SubscriptionsViewModel)
    viewModelOf(::RewardsViewModel)
    viewModelOf(::InvestmentsViewModel)
}
