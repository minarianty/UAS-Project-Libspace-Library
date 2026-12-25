package com.example.libspacelibrary

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import androidx.appcompat.app.AppCompatActivity
import com.example.libspacelibrary.auth.LoginActivity
import com.example.libspacelibrary.borrowing.BorrowingActivity
import com.example.libspacelibrary.catalog.CatalogActivity
import com.example.libspacelibrary.notification.NotificationsActivity
import com.example.libspacelibrary.profile.ProfileActivity
import com.example.libspacelibrary.user.UserDashboardActivity

object UserNavigation {
    private fun open(activity: Activity, target: Class<out Activity>) {
        if (activity.javaClass != target) activity.startActivity(Intent(activity, target))
    }

    fun styleBottom(activity: AppCompatActivity, active: String = "") {
        val items = listOf(
            "home" to R.id.navHome,
            "catalog" to R.id.navCatalog,
            "borrow" to R.id.navBorrow,
            "notifications" to R.id.navNotifications,
            "profile" to R.id.navProfile
        )

        items.forEach { (key, id) ->
            val item = activity.findViewById<View>(id) ?: return@forEach
            val selected = key == active
            item.isSelected = selected
            item.setBackgroundResource(
                if (selected) R.drawable.bg_nav_active else R.drawable.bg_nav_inactive
            )

            val tint = ContextCompat.getColor(
                activity,
                if (selected) R.color.primary else R.color.outline
            )
            if (item is ViewGroup) {
                for (index in 0 until item.childCount) {
                    when (val child = item.getChildAt(index)) {
                        is ImageView -> child.setColorFilter(tint)
                        is TextView -> {
                            child.setTextColor(tint)
                            child.setTypeface(
                                child.typeface,
                                if (selected) Typeface.BOLD else Typeface.NORMAL
                            )
                        }
                    }
                }
            }
        }

    }

    fun bindBottom(activity: AppCompatActivity, active: String = "") {
        styleBottom(activity, active)

        activity.findViewById<View>(R.id.navHome)?.setOnClickListener {
            open(activity, if (UserSession.isLoggedIn(activity)) UserDashboardActivity::class.java else landing_page::class.java)
        }
        activity.findViewById<View>(R.id.navCatalog)?.setOnClickListener {
            open(activity, CatalogActivity::class.java)
        }
        activity.findViewById<View>(R.id.navBorrow)?.setOnClickListener {
            open(activity, if (UserSession.isLoggedIn(activity)) BorrowingActivity::class.java else LoginActivity::class.java)
        }
        activity.findViewById<View>(R.id.navNotifications)?.setOnClickListener {
            open(activity, if (UserSession.isLoggedIn(activity)) NotificationsActivity::class.java else LoginActivity::class.java)
        }
        activity.findViewById<View>(R.id.navProfile)?.setOnClickListener {
            open(activity, if (UserSession.isLoggedIn(activity)) ProfileActivity::class.java else LoginActivity::class.java)
        }
    }

    fun bindHeader(activity: AppCompatActivity) {
        activity.findViewById<View>(R.id.btnHeaderNotifications)?.setOnClickListener {
            open(activity, if (UserSession.isLoggedIn(activity)) NotificationsActivity::class.java else LoginActivity::class.java)
        }
        val profileButton = activity.findViewById<TextView>(R.id.btnHeaderProfile)
        if (UserSession.isLoggedIn(activity)) {
            profileButton?.text = UserSession.name(activity).firstOrNull()?.uppercase() ?: "A"
        }
        profileButton?.setOnClickListener {
            open(activity, if (UserSession.isLoggedIn(activity)) ProfileActivity::class.java else LoginActivity::class.java)
        }
    }
}
