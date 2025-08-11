package com.example.adproject

import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Base64
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.adproject.api.ApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class QuestionFragment : Fragment() {

    companion object {
        private const val ARG_QUESTION_ID = "questionId"
        fun newInstance(questionId: Int) = QuestionFragment().apply {
            arguments = Bundle().apply { putInt(ARG_QUESTION_ID, questionId) }
        }
    }

    private var questionId: Int = 0
    private val api by lazy { ApiClient.api }

    // UI
    private lateinit var questionText: TextView
    private lateinit var questionImage: ImageView
    private lateinit var optionsGroup: RadioGroup
    private lateinit var confirmBtn: Button
    private lateinit var prevBtn: Button
    private lateinit var nextBtn: Button
    private lateinit var returnBtn: Button
    private lateinit var feedbackText: TextView

    // Data
    private var choices: List<String> = emptyList()
    private var correctAnswerIndex: Int = -1
    private var selectedOptionIndex: Int = -1
    private var isAnswered = false

    private val host: QuestionHost?
        get() = activity as? QuestionHost

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        questionId = arguments?.getInt(ARG_QUESTION_ID) ?: 0
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_question, container, false).also { view ->
        questionText = view.findViewById(R.id.questionText)
        questionImage = view.findViewById(R.id.questionImage)
        optionsGroup = view.findViewById(R.id.optionsGroup)
        confirmBtn = view.findViewById(R.id.confirmButton)
        prevBtn = view.findViewById(R.id.prevButton)
        nextBtn = view.findViewById(R.id.nextButton)
        returnBtn = view.findViewById(R.id.returnButton)
        feedbackText = view.findViewById(R.id.feedbackText)

        confirmBtn.setOnClickListener { onConfirmClicked() }
        prevBtn.setOnClickListener { navigatePrev() }
        nextBtn.setOnClickListener { goNext() }
        returnBtn.setOnClickListener {
            parentFragmentManager.popBackStack()
            host?.showMainUI()
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        loadAndDisplayQuestion()
        // 根据宿主能力决定是否启用“上一题”
        prevBtn.isEnabled = (host?.getPrevQuestionId(questionId) != null)
        nextBtn.isEnabled = true
    }

    private fun loadAndDisplayQuestion() {
        isAnswered = false
        selectedOptionIndex = -1
        feedbackText.visibility = View.GONE
        feedbackText.text = ""

        viewLifecycleOwner.lifecycleScope.launch {
            val resp = withContext(Dispatchers.IO) { api.getQuestionById(questionId) }
            if (!isAdded) return@launch

            if (resp.isSuccessful) {
                val dto = resp.body()?.data
                if (dto != null) {
                    questionText.text = dto.question
                    correctAnswerIndex = dto.answer
                    choices = dto.choices.orEmpty()

                    // 图片
                    if (!dto.image.isNullOrEmpty()) {
                        try {
                            val bmp = withContext(Dispatchers.IO) {
                                val bytes = Base64.decode(dto.image, Base64.DEFAULT)
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            }
                            if (isAdded) questionImage.setImageBitmap(bmp)
                        } catch (_: Exception) {
                            if (isAdded) questionImage.setImageResource(R.drawable.error_image)
                        }
                    } else {
                        questionImage.setImageResource(R.drawable.placeholder_image)
                    }

                    // 选项
                    optionsGroup.removeAllViews()
                    choices.forEach { text ->
                        val rb = RadioButton(requireContext()).apply {
                            id = View.generateViewId()
                            this.text = text
                            setPadding(8, 8, 8, 8)
                        }
                        optionsGroup.addView(rb)
                    }
                    optionsGroup.setOnCheckedChangeListener { group, checkedId ->
                        selectedOptionIndex =
                            group.indexOfChild(group.findViewById(checkedId))
                    }

                    // 刷新“上一题”可用性
                    prevBtn.isEnabled = (host?.getPrevQuestionId(questionId) != null)
                } else {
                    Toast.makeText(requireContext(), "题目数据为空", Toast.LENGTH_SHORT).show()
                }
            } else {
                Toast.makeText(requireContext(), "加载失败：${resp.code()}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun onConfirmClicked() {
        if (selectedOptionIndex == -1) {
            Toast.makeText(requireContext(), "请选择一个选项", Toast.LENGTH_SHORT).show()
            return
        }
        val correctLocal = (selectedOptionIndex == correctAnswerIndex)
        val msg = if (correctLocal) "✅ 答对了！"
        else "❌ 答错了，正确答案是：${choices.getOrNull(correctAnswerIndex) ?: "-"}"

        feedbackText.text = msg
        feedbackText.visibility = View.VISIBLE

        // 提交记录到后端
        viewLifecycleOwner.lifecycleScope.launch {
            var correctByServer: Boolean? = null
            try {
                val rsp = withContext(Dispatchers.IO) {
                    api.answerQuestion(
                        id = questionId,
                        correct = if (correctLocal) 1 else 0,
                        param = selectedOptionIndex
                    )
                }
                if (rsp.isSuccessful) {
                    // 如果你的后端会在 data 里返回是否正确（如 correct / isCorrect），这里尽量兼容解析
                    val body = rsp.body()
                    val anyData = body?.data
                    // （可选）根据你的具体返回体替换下方解析逻辑
                    // 这里只做容错：以本地判定为准，服务端返回就覆盖
                    try {
                        // 假设 data 是 Map-like（Gson 转换后），且包含 correct 或 isCorrect
                        val str = anyData?.toString()?.lowercase()
                        if (str?.contains("correct=true") == true || str?.contains("iscorrect=true") == true) {
                            correctByServer = true
                        } else if (str?.contains("correct=false") == true || str?.contains("iscorrect=false") == true) {
                            correctByServer = false
                        }
                    } catch (_: Exception) {}
                    Toast.makeText(requireContext(), "提交成功", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(requireContext(), "提交失败", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                Toast.makeText(requireContext(), "网络错误", Toast.LENGTH_SHORT).show()
            } finally {
                // 回传给宿主（用于推荐列表更新等）
                host?.onAnswered(
                    questionId = questionId,
                    selectedIndex = selectedOptionIndex,
                    isCorrect = correctByServer ?: correctLocal
                )
            }
        }

        isAnswered = true
    }

    private fun goNext() {
        val h = host ?: run {
            Toast.makeText(requireContext(), "没有下一题", Toast.LENGTH_SHORT).show()
            return
        }
        nextBtn.isEnabled = false
        h.getNextQuestionIdOrLoad(questionId) { nextId ->
            if (!isAdded) return@getNextQuestionIdOrLoad
            nextBtn.isEnabled = true
            if (nextId != null) {
                parentFragmentManager.beginTransaction()
                    .replace(R.id.fragmentContainer, newInstance(nextId))
                    .commit()
            } else {
                Toast.makeText(requireContext(), "已经是最后一题", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun navigatePrev() {
        val prevId = host?.getPrevQuestionId(questionId)
        if (prevId == null) {
            Toast.makeText(requireContext(), "已经是第一题", Toast.LENGTH_SHORT).show()
            return
        }
        parentFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, newInstance(prevId))
            .commit()
    }
}
