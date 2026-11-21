package com.example.doyouremember.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.example.doyouremember.R

// Fragment for displaying the primary task list
class TaskListFragment : Fragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        // Inflate placeholder layout for task list fragment
        return inflater.inflate(R.layout.fragment_task_list, container, false)
    }
}
