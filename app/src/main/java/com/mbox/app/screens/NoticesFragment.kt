package com.mbox.app.screens

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.mbox.app.MBoxApplication
import com.mbox.app.adapters.NoticeAdapter
import com.mbox.app.databinding.FragmentNoticesBinding
import kotlinx.coroutines.launch

class NoticesFragment : Fragment() {

    private var _binding: FragmentNoticesBinding? = null
    private val binding get() = _binding!!
    private lateinit var app: MBoxApplication

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentNoticesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        app = requireActivity().application as MBoxApplication

        val adapter = NoticeAdapter()
        binding.rvNotices.layoutManager = LinearLayoutManager(requireContext())
        binding.rvNotices.adapter = adapter

        viewLifecycleOwner.lifecycleScope.launch {
            app.contentRepository.notices.collect { notices ->
                adapter.submitList(notices)
                binding.tvEmptyNotices.visibility = if (notices.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
