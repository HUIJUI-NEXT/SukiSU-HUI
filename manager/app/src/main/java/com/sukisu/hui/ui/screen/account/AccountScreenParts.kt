package com.sukisu.hui.ui.screen.account

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.AccountSession

/** Sign-in form: credentials, password reveal, forgot-password and device-login entries. */
@Composable
internal fun AuthLoginSection(
    login: String,
    onLoginChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    showPassword: Boolean,
    onShowPasswordChange: (Boolean) -> Unit,
    state: AccountUiState,
    viewModel: AccountViewModel,
    onSwitchToRegister: () -> Unit,
) {
    OutlinedTextField(
        value = login,
        onValueChange = onLoginChange,
        label = { Text(stringResource(R.string.account_login_field)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = password,
        onValueChange = onPasswordChange,
        label = { Text(stringResource(R.string.account_password)) },
        singleLine = true,
        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { onShowPasswordChange(!showPassword) }) {
                Icon(
                    if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = stringResource(R.string.account_show_password),
                )
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = { viewModel.login(state.baseUrl, login.trim(), password) },
        enabled = !state.submitting && login.isNotBlank() && password.isNotBlank(),
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (state.submitting) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Text(stringResource(R.string.account_login))
        }
    }
    OutlinedButton(
        onClick = viewModel::openForgotPassword,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.account_forgot_password))
    }
    OutlinedButton(
        onClick = {
            onSwitchToRegister()
            viewModel.clearNotice()
        },
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.account_register_link))
    }
    HorizontalDivider()
    Text(
        stringResource(R.string.account_device_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FilledTonalButton(
        onClick = viewModel::startDeviceLogin,
        enabled = !state.submitting && state.deviceLogin == null,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(
            imageVector = Icons.Rounded.VpnKey,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.size(8.dp))
        Text(stringResource(R.string.account_device_login))
    }
}

/** Sign-up form: username, display name, email and the length-checked password. */
@Composable
internal fun AuthRegisterSection(
    username: String,
    onUsernameChange: (String) -> Unit,
    displayName: String,
    onDisplayNameChange: (String) -> Unit,
    email: String,
    onEmailChange: (String) -> Unit,
    registerPassword: String,
    onRegisterPasswordChange: (String) -> Unit,
    baseUrl: String,
    state: AccountUiState,
    viewModel: AccountViewModel,
    onSwitchToLogin: () -> Unit,
) {
    OutlinedTextField(
        value = username,
        onValueChange = onUsernameChange,
        label = { Text(stringResource(R.string.account_username)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = displayName,
        onValueChange = onDisplayNameChange,
        label = { Text(stringResource(R.string.account_author_display)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = email,
        onValueChange = onEmailChange,
        label = { Text(stringResource(R.string.account_email)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = registerPassword,
        onValueChange = onRegisterPasswordChange,
        label = { Text(stringResource(R.string.account_password_min)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = {
            viewModel.register(
                baseUrl = baseUrl,
                username = username.trim(),
                displayName = displayName.trim(),
                email = email.trim(),
                password = registerPassword,
            )
        },
        enabled = !state.submitting && username.isNotBlank() && email.isNotBlank() && registerPassword.length >= 8,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (state.submitting) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Text(stringResource(R.string.account_register))
        }
    }
    TextButton(
        onClick = {
            onSwitchToLogin()
            viewModel.clearNotice()
        },
        shapes = ButtonDefaults.shapes(),
    ) {
        Text(stringResource(R.string.account_login_link))
    }
}

/** Source list dropdown of the account source card. */
@Composable
internal fun SourcePickerMenu(
    expanded: Boolean,
    sources: List<AccountSource>,
    sessions: Map<String, AccountSession>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        sources.forEach { source ->
            val session = sessions[source.baseUrl]
            DropdownMenuItem(
                text = {
                    Column {
                        Text(sourceLabel(source), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (session != null) {
                                stringResource(
                                    R.string.account_source_signed_in,
                                    session.user.username,
                                )
                            } else {
                                stringResource(R.string.account_source_signed_out)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (session != null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                },
                onClick = {
                    onDismiss()
                    onSelect(source.baseUrl)
                },
            )
        }
    }
}